"""End-to-end check of the running stack.

    docker compose exec backend python smoke_test.py
    docker compose cp my_clip.mp4 backend:/tmp/clip.mp4
    docker compose exec backend python smoke_test.py /tmp/clip.mp4
"""
from __future__ import annotations

import io
import sys
import uuid

import cv2
import httpx
import numpy as np
from PIL import Image


def sample_clip(seconds: int = 3, fps: int = 20) -> bytes:
    path = "/tmp/smoke.mp4"
    writer = cv2.VideoWriter(path, cv2.VideoWriter_fourcc(*"mp4v"), fps, (320, 240))
    for i in range(seconds * fps):
        frame = np.full((240, 320, 3), 200, np.uint8)
        cv2.circle(frame, (40 + i * 3, 120), 12, (40, 40, 40), -1)
        writer.write(frame)
    writer.release()
    with open(path, "rb") as handle:
        return handle.read()


def check(name: str, response: httpx.Response, status: int) -> None:
    if response.status_code != status:
        print(f"FAIL  {name}: HTTP {response.status_code} {response.text[:400]}")
        sys.exit(1)
    print(f"PASS  {name}")


def main() -> None:
    clip = open(sys.argv[1], "rb").read() if len(sys.argv) > 1 else sample_clip()
    with httpx.Client(base_url="http://localhost:8000", timeout=240) as api:
        check("backend health", api.get("/health"), 200)
        tag = uuid.uuid4().hex[:8]
        user = {"email": f"smoke{tag}@example.com", "username": f"smoke{tag}", "password": f"Smoke-{tag}-Aa1!"}
        check("register", api.post("/api/v1/auth/register", json=user), 201)
        login = api.post("/api/v1/auth/login", json={"email": user["email"], "password": user["password"]})
        check("login", login, 200)
        api.headers["Authorization"] = f"Bearer {login.json()['access_token']}"

        check("YOLO service reachable from backend", api.get("/api/v1/larvae/detect/health"), 200)
        res = api.post("/api/v1/larvae/detect", files={"file": ("clip.mp4", clip, "video/mp4")})
        check("larvae detection", res, 200)
        body = res.json()
        print(f"      model={body['model']} frames={body['processed_frames']} found={body['total_detection_counts'] or 'nothing'}")
        video = api.get(body["processed_video"]["url"])
        check("annotated video download", video, 200)
        check("save label", api.post(f"/api/v1/larvae/detections/{body['detection_id']}/label", json={"label": "unsure"}), 200)

        buffer = io.BytesIO()
        Image.fromarray(np.random.default_rng(0).integers(0, 255, (300, 300, 3), np.uint8)).save(buffer, "JPEG")
        check("adult classification", api.post("/api/v1/adult/submit", files={"file": ("a.jpg", buffer.getvalue(), "image/jpeg")}), 201)
    print("\nAll checks passed.")


if __name__ == "__main__":
    main()
