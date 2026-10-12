"""当前用户信息。"""

from __future__ import annotations

from fastapi import APIRouter

from app.deps import CurrentUser
from app.envelope import ok
from app.security import to_millis

router = APIRouter(prefix="/api/v1", tags=["me"])


@router.get("/me", summary="获取当前用户")
async def me(user: CurrentUser):
    return ok(
        {
            "id": user.id,
            "email": user.email,
            "created_at": to_millis(user.created_at),
        }
    )