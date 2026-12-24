FROM python:3.11-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1

WORKDIR /app

# Patch OS packages (e.g., libzstd1 CVE-2026-124851) while keeping image minimal
RUN apt-get update && \
    apt-get upgrade -y --no-install-recommends && \
    rm -rf /var/lib/apt/lists/*

# Create non-root user for inference runtime
RUN addgroup --system shopivo && adduser --system --ingroup shopivo shopivo

COPY requirements-inference.txt .
RUN pip install --no-cache-dir --default-timeout=120 --upgrade pip setuptools wheel && \
    pip install --no-cache-dir --default-timeout=120 -r requirements-inference.txt && \
    pip install --no-cache-dir --default-timeout=120 --upgrade "wheel>=0.46.2" "jaraco.context>=6.1.0"

COPY app ./app

RUN chown -R shopivo:shopivo /app
USER shopivo

EXPOSE 8090

# Default to disabled model unless explicitly configured at runtime
ENV FRAUD_INFERENCE_MODEL_ENABLED=false \
    FRAUD_INFERENCE_SCHEMA_VERSION=1.0.0

HEALTHCHECK --interval=30s --timeout=5s --start-period=10s --retries=3 \
    CMD python -c "import urllib.request; urllib.request.urlopen('http://127.0.0.1:8090/health', timeout=3)" || exit 1

CMD ["uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8090"]
