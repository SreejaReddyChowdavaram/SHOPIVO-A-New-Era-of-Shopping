"""
SHOPIVO ML Inference Service — FastAPI Application Entrypoint.
"""

from contextlib import asynccontextmanager
from fastapi import FastAPI, Request, status
from fastapi.responses import JSONResponse

from app.config import InferenceConfig
from app.middleware.auth import RequestSizeLimitMiddleware, SlidingWindowRateLimiter
from app.routes.health import router as health_router
from app.routes.predict import router as predict_router
from app.services.metrics_tracker import MetricsTracker
from app.services.model_loader import SecureModelLoader
from app.services.prediction_service import PredictionService
from app.utils.logging_utils import get_logger

logger = get_logger("shopivo_inference.main")


def create_app(config: InferenceConfig = None) -> FastAPI:
    if config is None:
        config = InferenceConfig.from_env()

    metrics = MetricsTracker()
    loader = SecureModelLoader(config=config, metrics=metrics)
    bundle = loader.load()
    prediction_service = PredictionService(bundle=bundle, metrics=metrics)

    @asynccontextmanager
    async def lifespan(app: FastAPI):
        logger.info(
            "Inference service started",
            extra={
                "extra_fields": {
                    "service": config.service_name,
                    "model_status": bundle.status,
                    "model_version": bundle.model_version,
                }
            },
        )
        yield

    app = FastAPI(
        title="SHOPIVO Fraud ML Inference Service",
        version=config.service_version,
        docs_url=None,
        redoc_url=None,
        openapi_url=None,
        lifespan=lifespan,
    )

    app.state.config = config
    app.state.api_token = config.api_token
    app.state.metrics = metrics
    app.state.model_bundle = bundle
    app.state.prediction_service = prediction_service
    app.state.rate_limiter = SlidingWindowRateLimiter(config.rate_limit_per_minute)

    app.add_middleware(RequestSizeLimitMiddleware, max_bytes=config.max_request_bytes)

    @app.exception_handler(Exception)
    async def safe_unhandled_exception_handler(request: Request, exc: Exception):
        logger.error("Unhandled exception: %s", type(exc).__name__)
        return JSONResponse(
            status_code=status.HTTP_500_INTERNAL_SERVER_ERROR,
            content={"detail": "Internal service error."},
        )

    app.include_router(health_router)
    app.include_router(predict_router)
    return app


app = create_app()
