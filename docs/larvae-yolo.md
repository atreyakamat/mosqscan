# Larvae detection with YOLO

## Flow

1. The app records or picks a 1–5 s video (server accepts up to 5.5 s).
2. `POST /api/v1/larvae/detect` on the backend forwards it to the `yolo` container.
3. The backend stores the original, the annotated video and a `record.json` under `media/larvae_dataset/<id>/`.
4. The app plays the annotated video and you label the clip (Aedes, Anopheles, Culex, not a larva, unsure).

All routes need a signed-in user, and you only see your own detections.

| Route | Purpose |
|---|---|
| `GET /api/v1/larvae/detect/health` | Is the YOLO service up |
| `POST /api/v1/larvae/detect` | Multipart field `file` |
| `GET /api/v1/larvae/detections/{id}/video` | Annotated MP4 |
| `POST /api/v1/larvae/detections/{id}/label` | `{"label": "aedes"}` |

## The model right now

`yolo11n.pt` is trained on COCO (people, buses, cats and so on). It has **no mosquito or larva class**. Use it to prove the pipeline works, not to identify anything.

## Test it

```bash
docker compose up -d --build
docker compose exec backend python smoke_test.py
# with your own clip
docker compose cp ./clip.mp4 backend:/tmp/clip.mp4
docker compose exec backend python smoke_test.py /tmp/clip.mp4
```

The smoke test creates a throwaway account in your local database.

## Fine-tune

1. Collect and label clips in the app.
2. Export frames:
   ```bash
   docker compose exec backend python export_larvae_frames.py
   docker compose cp backend:/app/media/larvae_frames ./larvae_frames
   ```
3. Draw boxes around each larva in CVAT or Label Studio and export in YOLO format. Keep all frames of one clip in the same split (train or validation), or the scores will look far better than they are.
4. Train:
   ```bash
   pip install ultralytics
   yolo detect train data=larvae.yaml model=yolo11n.pt epochs=100 imgsz=640
   ```
5. Copy `best.pt` to `yolo-service/models/`, then add to `.env`:
   ```
   YOLO_MODEL_PATH=/models/best.pt
   YOLO_MODEL_NAME=larvae-v1
   ```
6. `docker compose up -d yolo`

## Notes

- `YOLO_CONFIDENCE` changes the detection threshold.
- The app's "generic model" warning is hard-coded. Update it in `LarvaeCaptureScreen.kt` once your model is validated.
