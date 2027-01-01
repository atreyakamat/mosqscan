# Vectora AI

Identifies mosquitoes from a photo. Field researchers photograph an adult mosquito and get its genus (Aedes, Anopheles or Culex) with a confidence score.

> **Research prototype.** The classifier was trained on a small pilot dataset and has not been validated in the field. Don't use it for medical or diagnostic decisions. See [known limitations](docs/known-limitations.md).

<p>
  <img src="docs/screenshots/v3_tablet_home.png" alt="Home screen on a tablet" width="45%">
  <img src="docs/screenshots/tablet_final_result.png" alt="An identification result" width="45%">
</p>

## What it does

- **Android app:** takes a photo, works offline and uploads later when there's a connection.
- **Backend:** accounts, uploads, identification and history.
- **Larvae video:** measures movement in a video. It does not identify the genus of larvae.
- **Model registry:** tracks which model is approved, with checksums and test images.

## Stack

| Part | Built with |
|---|---|
| Android | Kotlin, Jetpack Compose, CameraX, Room, ONNX Runtime |
| Backend | Python, FastAPI, PostgreSQL, Redis, Celery, OpenCV |
| Models | EfficientNet-B0, exported to ONNX. Runs on a normal CPU |

## Run it

The compose file runs PostgreSQL, Redis, the backend, a video worker and the web app:

```bash
cp .env.example .env     # fill in your own values
docker compose up -d --build
```

API docs then open at `http://localhost:8000/docs`.

**Web app source is missing here.** `web/` and `vectora-ai-starter/` are links to separate Git repos and are empty when you clone this one, so the `web` service can't build until that code is added.

For Android, see [the setup guide](docs/android-setup.md).

## Documentation

[Architecture](docs/architecture.md) · [API](docs/backend-api.md) · [Database](docs/database.md) · [Docker](docs/docker-deployment.md) · [Models](docs/model-registry.md) · [Security](docs/security.md) · [Testing](docs/testing.md)
