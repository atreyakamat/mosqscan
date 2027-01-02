from __future__ import annotations

import logging
import os
import shutil
import subprocess
import tempfile
import threading
import uuid
from contextlib import asynccontextmanager
from pathlib import Path
from typing import Any

import cv2
from fastapi import FastAPI, File, HTTPException, UploadFile
from fastapi.responses import FileResponse
from pydantic import BaseModel
from ultralytics import YOLO

logging.basicConfig(level=logging.INFO)
logger = logging.getLogger("mosqscan.yolo")
# Drop fine-tuned weights into yolo-service/models/ and set YOLO_MODEL_PATH=/models/best.pt.
# With no path set, the generic COCO model baked into the image is used.
DEFAULT_MODEL_PATH = "/opt/weights/yolo11n.pt"
MODEL_PATH = Path(os.getenv("YOLO_MODEL_PATH") or DEFAULT_MODEL_PATH)
MODEL_NAME = os.getenv("YOLO_MODEL_NAME") or MODEL_PATH.stem
RESULTS_DIR = Path(os.getenv("YOLO_RESULTS_DIR", "/results"))
MAX_UPLOAD_BYTES = int(os.getenv("YOLO_MAX_UPLOAD_MB", "100")) * 1024 * 1024
MAX_VIDEO_SECONDS = float(os.getenv("YOLO_MAX_VIDEO_SECONDS", "300"))
FRAME_INTERVAL = max(0.1, float(os.getenv("YOLO_FRAME_INTERVAL_SECONDS", "0.5")))
CONFIDENCE = float(os.getenv("YOLO_CONFIDENCE", "0.25"))
INFERENCE_SIZE = int(os.getenv("YOLO_IMAGE_SIZE", "640"))
model: YOLO | None = None
model_lock = threading.Lock()  # ultralytics models are not thread-safe


class HealthResponse(BaseModel):
    status: str
    model_loaded: bool
    model: str


class DetectionObject(BaseModel):
    label: str
    confidence: float
    bbox: list[float]


class FrameDetections(BaseModel):
    frame: int
    timestamp: float
    objects: list[DetectionObject]


class VideoDetectionResponse(BaseModel):
    success: bool
    model: str
    original_video: dict[str, Any]
    processed_video: dict[str, Any]
    video_duration: float
    processed_frames: int
    detections: list[FrameDetections]
    total_detection_counts: dict[str, int]
    unique_classes: list[str]


@asynccontextmanager
async def lifespan(_: FastAPI):
    global model
    RESULTS_DIR.mkdir(parents=True, exist_ok=True)
    if not MODEL_PATH.is_file():
        raise RuntimeError(f"YOLO model weights not found at {MODEL_PATH}; put them in yolo-service/models/")
    model = YOLO(str(MODEL_PATH), task="detect")
    logger.info("Loaded YOLO model %s from %s on CPU", MODEL_NAME, MODEL_PATH)
    yield


app = FastAPI(title="MosqScan YOLO Inference", version="1.0.0", lifespan=lifespan)


@app.get("/health", response_model=HealthResponse)
def health() -> HealthResponse:
    return HealthResponse(status="healthy", model_loaded=model is not None, model=MODEL_NAME)


def save_upload(upload: UploadFile, suffixes: tuple[str, ...]) -> Path:
    suffix = Path(upload.filename or "upload").suffix.lower()
    if suffix not in suffixes:
        raise HTTPException(400, f"Unsupported file extension; accepted: {', '.join(suffixes)}")
    if upload.content_type and upload.content_type != "application/octet-stream" and not (upload.content_type.startswith("image/") if suffixes == (".jpg", ".jpeg", ".png", ".webp") else upload.content_type.startswith("video/")):
        raise HTTPException(400, "Unsupported content type")
    fd, path = tempfile.mkstemp(suffix=suffix)
    size = 0
    try:
        with os.fdopen(fd, "wb") as target:
            while chunk := upload.file.read(1024 * 1024):
                size += len(chunk)
                if size > MAX_UPLOAD_BYTES:
                    raise HTTPException(413, "Upload exceeds configured size limit")
                target.write(chunk)
    except Exception:
        Path(path).unlink(missing_ok=True)
        raise
    if size == 0:
        Path(path).unlink(missing_ok=True)
        raise HTTPException(400, "Uploaded file is empty")
    return Path(path)


def detections_for(frame: Any) -> list[DetectionObject]:
    assert model is not None
    with model_lock:
        result = model.predict(frame, device="cpu", conf=CONFIDENCE, imgsz=INFERENCE_SIZE, verbose=False)[0]
    detections = []
    for box in result.boxes:
        coords = [round(float(v), 2) for v in box.xyxy[0].tolist()]
        detections.append(DetectionObject(label=str(result.names[int(box.cls[0])]), confidence=round(float(box.conf[0]), 5), bbox=coords))
    return detections


def to_h264(path: Path) -> None:
    """OpenCV writes MPEG-4 Part 2, which many players reject. Re-encode to H.264."""
    converted = path.with_suffix(".h264.mp4")
    try:
        subprocess.run(
            ["ffmpeg", "-y", "-v", "error", "-i", str(path), "-vf", "scale=trunc(iw/2)*2:trunc(ih/2)*2",
             "-c:v", "libx264", "-preset", "veryfast", "-pix_fmt", "yuv420p", "-movflags", "+faststart",
             str(converted)],
            check=True, timeout=120,
        )
        converted.replace(path)
    except (OSError, subprocess.SubprocessError):
        logger.exception("H.264 conversion failed; keeping the original encoding")
        converted.unlink(missing_ok=True)


@app.post("/detect/image")
def detect_image(file: UploadFile = File(...)) -> dict[str, Any]:
    path = save_upload(file, (".jpg", ".jpeg", ".png", ".webp"))
    try:
        image = cv2.imread(str(path))
        if image is None:
            raise HTTPException(400, "Invalid or unsupported image")
        found = detections_for(image)
        logger.info("Image inference completed: %d objects", len(found))
        return {"success": True, "model": MODEL_NAME, "width": int(image.shape[1]), "height": int(image.shape[0]), "detections": [d.model_dump() for d in found]}
    finally:
        path.unlink(missing_ok=True)


@app.post("/detect/video", response_model=VideoDetectionResponse)
def detect_video(file: UploadFile = File(...)) -> VideoDetectionResponse:
    input_path = save_upload(file, (".mp4", ".mov", ".m4v", ".avi", ".mkv", ".webm"))
    result_id = uuid.uuid4().hex
    output_path = RESULTS_DIR / f"{result_id}.mp4"
    capture = cv2.VideoCapture(str(input_path))
    writer = None
    try:
        if not capture.isOpened():
            raise HTTPException(400, "Invalid or unsupported video")
        fps = capture.get(cv2.CAP_PROP_FPS)
        width = int(capture.get(cv2.CAP_PROP_FRAME_WIDTH))
        height = int(capture.get(cv2.CAP_PROP_FRAME_HEIGHT))
        frame_count = int(capture.get(cv2.CAP_PROP_FRAME_COUNT))
        if fps <= 0 or width <= 0 or height <= 0:
            raise HTTPException(400, "Video metadata is invalid")
        duration = frame_count / fps
        if duration > MAX_VIDEO_SECONDS:
            raise HTTPException(413, f"Video exceeds {MAX_VIDEO_SECONDS:g} second duration limit")
        writer = cv2.VideoWriter(str(output_path), cv2.VideoWriter_fourcc(*"mp4v"), fps, (width, height))
        if not writer.isOpened():
            raise HTTPException(500, "Could not create processed video")
        step = max(1, round(fps * FRAME_INTERVAL))
        detections: list[FrameDetections] = []
        counts: dict[str, int] = {}
        frame_index = 0
        processed = 0
        while True:
            ok, frame = capture.read()
            if not ok:
                break
            if frame_index % step == 0:
                found = detections_for(frame)
                for item in found:
                    x1, y1, x2, y2 = (int(v) for v in item.bbox)
                    cv2.rectangle(frame, (x1, y1), (x2, y2), (40, 220, 40), 2)
                    cv2.putText(frame, f"{item.label} {item.confidence:.2f}", (x1, max(18, y1 - 6)), cv2.FONT_HERSHEY_SIMPLEX, 0.55, (40, 220, 40), 2)
                    counts[item.label] = counts.get(item.label, 0) + 1
                detections.append(FrameDetections(frame=frame_index + 1, timestamp=round(frame_index / fps, 3), objects=found))
                processed += 1
            writer.write(frame)
            frame_index += 1
        writer.release()
        writer = None
        to_h264(output_path)
        logger.info("Video inference completed: %s, %d sampled frames", result_id, processed)
        return VideoDetectionResponse(success=True, model=MODEL_NAME, original_video={"filename": file.filename, "width": width, "height": height, "fps": round(fps, 3), "frame_count": frame_count}, processed_video={"filename": output_path.name, "url": f"/results/{output_path.name}"}, video_duration=round(duration, 3), processed_frames=processed, detections=detections, total_detection_counts=counts, unique_classes=sorted(counts))
    finally:
        capture.release()
        if writer is not None:
            writer.release()
        input_path.unlink(missing_ok=True)
        if output_path.exists() and output_path.stat().st_size == 0:
            output_path.unlink(missing_ok=True)


@app.get("/results/{filename}")
def get_result(filename: str) -> FileResponse:
    if Path(filename).name != filename or not filename.endswith(".mp4"):
        raise HTTPException(404, "Result not found")
    path = RESULTS_DIR / filename
    if not path.is_file():
        raise HTTPException(404, "Result not found")
    return FileResponse(path, media_type="video/mp4", filename=filename)
