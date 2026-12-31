import hmac
from fastapi import Header, HTTPException, status

from app.core.config import load_settings


def verify_service_token(x_service_token: str | None = Header(default=None, alias="X-Service-Token")) -> None:
    expected = load_settings().internal_service_token
    if not expected:
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail="INTERNAL_SERVICE_TOKEN is not configured on AI service.",
        )
    if not x_service_token or not hmac.compare_digest(x_service_token, expected):
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Invalid or missing service token.",
        )
