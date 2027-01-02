"""Larvae object detection: validates a clip, runs it through the YOLO service, stores it.

Each clip is kept under MEDIA_STORAGE_PATH/larvae_dataset/<id>/ so that labelled
clips can later be used to fine-tune a larvae model.
"""
from __future__ import annotations

import json
import logging
import re
import tempfile
import uuid
from datetime import datetime, timezone
from pathlib import Path
from typing import Literal

import httpx
from fastapi import APIRouter, Depends, File, HTTPException, UploadFile
from fastapi.concurrency import run_in_threadpool
from fastapi.responses import FileResponse
from pydantic import BaseModel

from app.config import settings
from app.db.models import User
from app.dependencies import get_current_user
from app.services.larvae_service import validate_video_duration

logger = logging.getLogger(__name__)
router = APIRouter(prefix="/larvae", tags=["larvae-detection"])

LarvaeLabel = Literal["aedes", "anopheles", "culex", "not_larva", "unsure"]
_SUFFIXES = (".mp4", ".mov", ".m4v", ".webm", ".mkv", ".avi")


class LabelRequest(BaseModel):
    label: LarvaeLabel


def _fail(status_code: int, code: str, message: str) -> HTTPException:
    return HTTPException(status_code, detail={"error_code": code, "message": message})


_NOT_FOUND = "Detection not found"
_RECORD = "record.json"


def _duration_error(data: bytes, suffix: str) -> str | None:
    with tempfile.NamedTemporaryFile(suffix=suffix) as tmp:
        tmp.write(data)
        tmp.flush()
        return validate_video_duration(tmp.name)[1]


def _dataset_root() -> Path:
    return Path(settings.MEDIA_STORAGE_PATH) / "larvae_dataset"


def _owned_record(detection_id: str, user_id: str) -> tuple[Path, dict]:
    if not re.fullmatch(r"[0-9a-f]{32}", detection_id):
        raise _fail(404, "NOT_FOUND", _NOT_FOUND)
    folder = _dataset_root() / detection_id
    try:
        record = json.loads((folder / _RECORD).read_text())
    except (OSError, ValueError):
        raise _fail(404, "NOT_FOUND", _NOT_FOUND)
    if record.get("user_id") != user_id:
        raise _fail(404, "NOT_FOUND", _NOT_FOUND)
    return folder, record


@router.get("/detect/health")
async def detector_health(current_user: User = Depends(get_current_user)):
    try:
        async with httpx.AsyncClient(base_url=settings.YOLO_SERVICE_URL, timeout=5) as client:
            response = await client.get("/health")
            response.raise_for_status()
            return response.json()
    except httpx.HTTPError:
        raise _fail(503, "DETECTOR_UNAVAILABLE", "Larvae detection service is not reachable")


@router.post("/detect")
async def detect_larvae(
    file: UploadFile = File(...),
    current_user: User = Depends(get_current_user),
):
    """Run a 1-5 second clip through YOLO. The model is generic until fine-tuned."""
    suffix = Path(file.filename or "clip.mp4").suffix.lower() or ".mp4"
    if suffix not in _SUFFIXES:
        raise _fail(422, "INVALID_FILE_TYPE", "Unsupported video format")
    limit = settings.MAX_VIDEO_SIZE_MB * 1024 * 1024
    data = await file.read(limit + 1)
    if len(data) > limit:
        raise _fail(422, "FILE_TOO_LARGE", f"Video exceeds {settings.MAX_VIDEO_SIZE_MB}MB limit")

    error = await run_in_threadpool(_duration_error, data, suffix)
    if error == "VIDEO_TOO_SHORT":
        raise _fail(422, error, "The video must be at least 1 second.")
    if error == "VIDEO_TOO_LONG":
        raise _fail(422, error, "The video must not exceed 5 seconds.")
    if error:
        raise _fail(422, error, "Video is corrupted or unreadable")

    try:
        async with httpx.AsyncClient(
            base_url=settings.YOLO_SERVICE_URL, timeout=settings.YOLO_TIMEOUT_SECONDS
        ) as client:
            response = await client.post(
                "/detect/video", files={"file": (f"clip{suffix}", data, "video/mp4")}
            )
            response.raise_for_status()
            result = response.json()
            annotated = await client.get(result["processed_video"]["url"])
            annotated.raise_for_status()
    except (httpx.HTTPError, KeyError, ValueError):
        logger.exception("YOLO service call failed")
        raise _fail(503, "DETECTOR_UNAVAILABLE", "Larvae detection service failed or is not running")

    detection_id = uuid.uuid4().hex
    folder = _dataset_root() / detection_id
    folder.mkdir(parents=True)
    (folder / f"original{suffix}").write_bytes(data)
    (folder / "annotated.mp4").write_bytes(annotated.content)

    result["detection_id"] = detection_id
    result["processed_video"] = {"url": f"/api/v1/larvae/detections/{detection_id}/video"}
    record = {
        "user_id": current_user.id,
        "created_at": datetime.now(timezone.utc).isoformat(),
        "original": f"original{suffix}",
        "label": None,
        "result": result,
    }
    (folder / _RECORD).write_text(json.dumps(record))
    return result


@router.get("/detections/{detection_id}/video")
def detection_video(detection_id: str, current_user: User = Depends(get_current_user)):
    folder, _ = _owned_record(detection_id, current_user.id)
    return FileResponse(folder / "annotated.mp4", media_type="video/mp4")


@router.post("/detections/{detection_id}/label")
def label_detection(
    detection_id: str,
    payload: LabelRequest,
    current_user: User = Depends(get_current_user),
):
    """Record the researcher's own identification of the clip."""
    folder, record = _owned_record(detection_id, current_user.id)
    record["label"] = payload.label
    record["labelled_at"] = datetime.now(timezone.utc).isoformat()
    (folder / _RECORD).write_text(json.dumps(record))
    return {"detection_id": detection_id, "label": payload.label}
