from __future__ import annotations

import secrets
from fastapi import HTTPException, Request, status


UNAUTHORIZED = HTTPException(
    status_code=status.HTTP_401_UNAUTHORIZED,
    detail="Missing or invalid X-APP-TOKEN header",
    headers={"WWW-Authenticate": "Bearer"},
)

SYNC_UNAUTHORIZED = HTTPException(
    status_code=status.HTTP_401_UNAUTHORIZED,
    detail="Missing or invalid X-Sync-Token header",
    headers={"WWW-Authenticate": "Bearer"},
)


def enforce_token(request: Request, expected_password: str) -> None:
    """Ensure the provided request includes the configured access token."""
    provided = request.headers.get("X-APP-TOKEN")
    if not provided:
        raise UNAUTHORIZED
    if not secrets.compare_digest(provided, expected_password):
        raise UNAUTHORIZED


def enforce_sync_token(request: Request, expected_token: str) -> None:
    """Ensure the provided request includes the configured sync token."""
    provided = request.headers.get("X-Sync-Token")
    if not provided:
        raise SYNC_UNAUTHORIZED
    if not secrets.compare_digest(provided, expected_token):
        raise SYNC_UNAUTHORIZED
