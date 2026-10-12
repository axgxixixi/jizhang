"""记账路由：列表、汇总、批量幂等上传、删除。

按约定，路由函数只做参数搬运与信封包装，规则全在 `services/transactions.py`。
"""

from __future__ import annotations

from fastapi import APIRouter, Query

from app.deps import CurrentUser, DbSession
from app.envelope import ok
from app.schemas import BatchUploadRequest
from app.services import ratelimit, transactions

router = APIRouter(prefix="/api/v1/transactions", tags=["transactions"])


@router.get("", summary="记录列表（时间区间 + 分页）")
async def list_transactions(
    user: CurrentUser,
    db: DbSession,
    start_ms: int | None = Query(None, description="起始时间（毫秒，含）"),
    end_ms: int | None = Query(None, description="结束时间（毫秒，不含）"),
    limit: int = Query(100, ge=1, le=500),
    offset: int = Query(0, ge=0),
):
    page = await transactions.list_transactions(
        db, user, start_ms=start_ms, end_ms=end_ms, limit=limit, offset=offset
    )
    return ok(page.model_dump())


@router.get("/summary", summary="区间汇总（收入 / 支出 / 结余）")
async def summary(
    user: CurrentUser,
    db: DbSession,
    start_ms: int | None = Query(None, description="起始时间（毫秒，含）"),
    end_ms: int | None = Query(None, description="结束时间（毫秒，不含）"),
):
    result = await transactions.summarize(db, user, start_ms=start_ms, end_ms=end_ms)
    return ok(result.model_dump())


@router.get("/stats", summary="全局统计（总记录 / 记账天数 / 最早记录）")
async def stats(
    user: CurrentUser,
    db: DbSession,
    tz_offset_minutes: int = Query(
        0, ge=-720, le=840, description="客户端时区偏移（分钟），用于按当地自然日计算记账天数"
    ),
):
    result = await transactions.stats(db, user, tz_offset_minutes=tz_offset_minutes)
    return ok(result.model_dump())


@router.post("/batch", summary="批量幂等上传（通知 / 离线补传）")
async def batch_upload(payload: BatchUploadRequest, user: CurrentUser, db: DbSession):
    # 限流命中 2002 时客户端保留队列、退避重试即可，不会丢数据
    await ratelimit.tx_upload(user.id)
    result = await transactions.bulk_upload(db, user, payload.items)
    return ok(result.model_dump())


@router.delete("/{tx_id}", summary="删除一条记录")
async def delete_transaction(tx_id: int, user: CurrentUser, db: DbSession):
    await transactions.delete_transaction(db, user, tx_id)
    return ok(None)