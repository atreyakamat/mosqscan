"""Backend <-> YOLO proxy tests with the YOLO service faked."""
from __future__ import annotations

import io

import httpx
import pytest

from app.api import detect
from app.config import settings
from tests.conftest import create_test_video


@pytest.fixture
def fake_yolo(monkeypatch, tmp_path):
    monkeypatch.setattr(settings, "MEDIA_STORAGE_PATH", str(tmp_path))

    def handler(request: httpx.Request) -> httpx.Response:
        if request.url.path == "/detect/video":
            return httpx.Response(200, json={
                "success": True, "model": "fake", "video_duration": 2.0,
                "processed_frames": 4, "detections": [], "total_detection_counts": {},
                "unique_classes": [], "processed_video": {"url": "/results/a.mp4"},
            })
        return httpx.Response(200, content=b"annotated")

    real_client = httpx.AsyncClient
    monkeypatch.setattr(
        detect.httpx, "AsyncClient",
        lambda **kw: real_client(transport=httpx.MockTransport(handler), **kw),
    )
    return tmp_path


def _post(client, headers, frames):
    return client.post(
        "/api/v1/larvae/detect", headers=headers,
        files={"file": ("c.mp4", io.BytesIO(create_test_video(frames=frames)), "video/mp4")},
    )


def test_detect_stores_clip_and_label(client, test_user, second_user, fake_yolo):
    res = _post(client, test_user["headers"], 200)
    assert res.status_code == 200, res.text
    det = res.json()["detection_id"]
    folder = fake_yolo / "larvae_dataset" / det
    assert (folder / "original.mp4").exists()

    url = res.json()["processed_video"]["url"]
    assert client.get(url, headers=test_user["headers"]).content == b"annotated"
    assert client.get(url, headers=second_user["headers"]).status_code == 404

    labelled = client.post(
        f"/api/v1/larvae/detections/{det}/label",
        headers=test_user["headers"], json={"label": "aedes"},
    )
    assert labelled.status_code == 200
    assert '"label": "aedes"' in (folder / "record.json").read_text()


def test_detect_rejects_short_clip(client, test_user, fake_yolo):
    res = _post(client, test_user["headers"], 50)
    assert res.status_code == 422
    assert res.json()["error_code"] == "VIDEO_TOO_SHORT"


def test_detect_requires_login(client, fake_yolo):
    assert _post(client, {}, 200).status_code == 401
