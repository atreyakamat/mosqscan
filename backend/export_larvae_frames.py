"""Export frames from labelled larvae clips, ready for bounding-box annotation.

    docker compose exec backend python export_larvae_frames.py
    docker compose cp backend:/app/media/larvae_frames ./larvae_frames

Labels given in the app describe the whole clip, not each larva, so the frames
still need boxes drawn (CVAT, Label Studio) before YOLO can be fine-tuned.
"""

import argparse
import json
import os
from pathlib import Path

import cv2


def export(media: Path, every: int) -> dict[str, int]:
    counts: dict[str, int] = {}
    for record_file in sorted((media / "larvae_dataset").glob("*/record.json")):
        record = json.loads(record_file.read_text())
        label = record.get("label")
        if not label or label == "unsure":
            continue
        target = media / "larvae_frames" / label
        target.mkdir(parents=True, exist_ok=True)
        capture = cv2.VideoCapture(str(record_file.parent / record["original"]))
        index = 0
        while True:
            ok, frame = capture.read()
            if not ok:
                break
            if index % every == 0:
                cv2.imwrite(str(target / f"{record_file.parent.name}_{index:04d}.jpg"), frame)
                counts[label] = counts.get(label, 0) + 1
            index += 1
        capture.release()
    return counts


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--every", type=int, default=5, help="keep one frame in N (default 5)")
    parser.add_argument("--media", default=os.getenv("MEDIA_STORAGE_PATH", "/app/media"))
    args = parser.parse_args()
    result = export(Path(args.media), max(1, args.every))
    print(result or "No labelled clips found.")
