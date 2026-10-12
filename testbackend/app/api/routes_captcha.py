"""点选验证码路由：出题与校验。

两条接口都按 IP 限流且**共享配额**；答案（bbox 热区）只存服务端 Redis，
接口只回图片与提示文字。校验通过后签发一次性凭证，供登录 / 发码接口消费。
"""

from __future__ import annotations

import base64

from fastapi import APIRouter, Request, Response

from app.config import settings
from app.deps import client_ip
from app.envelope import ok
from app.schemas import CaptchaVerifyRequest
from app.services import captcha, ratelimit

router = APIRouter(prefix="/api/v1/captcha", tags=["captcha"])


@router.get("", summary="获取点选验证码")
async def new_captcha(request: Request, response: Response):
    await ratelimit.captcha(client_ip(request))
    captcha_id, result = await captcha.issue()

    # 验证码是一次性的，别让任何中间层（代理/客户端）缓存
    response.headers["Cache-Control"] = "no-store"
    return ok(
        {
            "captcha_id": captcha_id,
            "image": "data:image/png;base64," + base64.b64encode(result.png).decode("ascii"),
            "tips": result.tips,
            "count": len(result.answer),
            "width": settings.CAPTCHA_WIDTH,
            "height": settings.CAPTCHA_HEIGHT,
            "expire": settings.CAPTCHA_TTL_SECONDS,
        }
    )


@router.post("/verify", summary="提交点击坐标，通过后签发一次性凭证")
async def verify(payload: CaptchaVerifyRequest, request: Request, response: Response):
    await ratelimit.captcha(client_ip(request))
    token = await captcha.verify(payload.captcha_id, [(p.x, p.y) for p in payload.points])

    response.headers["Cache-Control"] = "no-store"
    return ok({"captcha_token": token, "expire": settings.CAPTCHA_TOKEN_TTL_SECONDS})