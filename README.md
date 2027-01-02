# Vectora AI

Community mosquito surveillance: adult mosquitoes from a photo, larvae from a short video. Field researchers photograph an adult mosquito and get its genus (Aedes, Anopheles or Culex) with a confidence score.

> **Research prototype.** The classifier was trained on a small pilot dataset and has not been validated in the field. Don't use it for medical or diagnostic decisions. See [known limitations](docs/known-limitations.md).

<p>
  <img src="docs/screenshots/v3_tablet_home.png" alt="Home screen on a tablet" width="45%">
  <img src="docs/screenshots/tablet_final_result.png" alt="An identification result" width="45%">
</p>

## What it does

- **Android app:** takes a photo, works offline and uploads later when there's a connection.
- **Backend:** accounts, uploads, identification and history.
- **Larvae video:** record 1–5 seconds, run it through YOLO, watch the boxed result and label it. The bundled model is general-purpose and **cannot identify larvae** until you fine-tune it. See [larvae YOLO](docs/larvae-yolo.md).
- **Model registry:** tracks which model is approved, with checksums and test images.

## Stack

| Part | Built with |
|---|---|
| Android | Kotlin, Jetpack Compose, CameraX, Room, ONNX Runtime |
| Backend | Python, FastAPI, PostgreSQL, Redis, Celery, OpenCV |
| Models | Adults: EfficientNet-B0 (ONNX). Larvae: Ultralytics YOLO in its own container. Both run on CPU |

## Run it

The compose file runs PostgreSQL, Redis, the backend, a video worker, the YOLO service and Ollama:

```bash
cp .env.example .env     # fill in your own values
docker compose up -d --build
```

API docs then open at `http://localhost:8000/docs`. Check the whole path with:

```bash
docker compose exec backend python smoke_test.py
```

**Web app source is missing here.** `web/` and `vectora-ai-starter/` are links to separate Git repos and are empty when you clone this one, so the `web` service only starts with `--profile web`, once that code is added.

For Android, see [the setup guide](docs/android-setup.md).

Specimen photos in the app are from Pise et al., Mendeley Data [10.17632/88s6fvgg2p.4](https://doi.org/10.17632/88s6fvgg2p.4), CC BY 4.0 (cropped and sharpened).

## Documentation

[Architecture](docs/architecture.md) · [API](docs/backend-api.md) · [Database](docs/database.md) · [Docker](docs/docker-deployment.md) · [Models](docs/model-registry.md) · [Security](docs/security.md) · [Testing](docs/testing.md) · [Larvae YOLO](docs/larvae-yolo.md)
