"""
SHOPIVO ML Inference Service — Health & Observability Routes.
"""

import sys
from fastapi import APIRouter, Depends, Request

from app.middleware.auth import verify_service_token
from app.schemas.fraud import HealthResponse, ModelHealthResponse, ReadinessResponse

router = APIRouter(tags=["health"])


@router.get("/health", response_model=HealthResponse)
def liveness(request: Request) -> HealthResponse:
    cfg = request.app.state.config
    return HealthResponse(
        status="UP",
        service=cfg.service_name,
        version=cfg.service_version,
    )


@router.get("/health/ready", response_model=ReadinessResponse)
def readiness(request: Request) -> ReadinessResponse:
    bundle = request.app.state.model_bundle
    return ReadinessResponse(
        status="READY" if bundle.status == "READY" else "DEGRADED_DISABLED",
        model_status=bundle.status,
        model_loaded=bundle.status == "READY",
        feature_schema_version=bundle.feature_schema_version,
    )


@router.get(
    "/health/model",
    response_model=ModelHealthResponse,
    dependencies=[Depends(verify_service_token)],
)
def model_health(request: Request) -> ModelHealthResponse:
    bundle = request.app.state.model_bundle
    metrics = request.app.state.metrics
    return ModelHealthResponse(
        service_status="UP",
        python_version=sys.version.split()[0],
        model_status=bundle.status,
        model_loaded=bundle.status == "READY",
        model_name=bundle.model_name,
        loaded_model_version=bundle.model_version,
        feature_schema_version=bundle.feature_schema_version,
        checksum_verified=bundle.checksum_verified,
        load_error=bundle.load_error,
        metrics=metrics.snapshot(),
    )
