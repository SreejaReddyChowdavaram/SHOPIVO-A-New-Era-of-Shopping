"""
SHOPIVO ML Inference Service — Prediction Routes.
"""

from fastapi import APIRouter, Depends, HTTPException, Request, status

from app.middleware.auth import verify_service_token
from app.schemas.fraud import FraudPredictRequest, FraudPredictResponse

router = APIRouter(prefix="/api/v1/fraud", tags=["fraud-inference"])


@router.post(
    "/predict",
    response_model=FraudPredictResponse,
    dependencies=[Depends(verify_service_token)],
)
def predict_fraud(payload: FraudPredictRequest, request: Request) -> FraudPredictResponse:
    prediction_service = request.app.state.prediction_service
    try:
        return prediction_service.predict(payload)
    except ValueError as exc:
        raise HTTPException(
            status_code=status.HTTP_422_UNPROCESSABLE_ENTITY,
            detail=str(exc),
        ) from exc
    except RuntimeError as exc:
        raise HTTPException(
            status_code=status.HTTP_500_INTERNAL_SERVER_ERROR,
            detail="Internal inference error.",
        ) from exc
