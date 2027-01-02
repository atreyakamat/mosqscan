FROM python:3.11-slim

ENV PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1 YOLO_CONFIG_DIR=/tmp/ultralytics
WORKDIR /app
RUN apt-get update && apt-get install -y --no-install-recommends libglib2.0-0 libgomp1 libgl1 ffmpeg curl \
    && rm -rf /var/lib/apt/lists/* \
    && useradd --create-home --uid 10001 appuser
# CPU-only PyTorch. The default PyPI wheels pull several GB of CUDA libraries.
RUN pip install --no-cache-dir --only-binary :all: torch==2.5.1 torchvision==0.20.1 --index-url https://download.pytorch.org/whl/cpu
COPY requirements.txt .
RUN pip install --no-cache-dir --only-binary :all: -r requirements.txt
# Generic COCO weights, baked in so the service starts with no manual download.
RUN mkdir -p /opt/weights \
    && curl --proto '=https' --tlsv1.2 -fsSL -o /opt/weights/yolo11n.pt https://github.com/ultralytics/assets/releases/download/v8.3.0/yolo11n.pt
COPY app.py .
RUN mkdir -p /models /results && chown -R appuser:appuser /models /results /app
USER appuser
EXPOSE 8001
CMD ["uvicorn", "app:app", "--host", "0.0.0.0", "--port", "8001"]
