"""记账服务：列表、汇总、批量幂等上传、删除。

路由只做参数搬运，规则全在这里。

约定：
- 对外时间一律**毫秒**；查询区间是 `[start_ms, end_ms)`，`end` 排他
- 金额单位「分」，恒为正，方向看 `direction`
- `dedup_key` 由客户端生成，`(user_id, dedup_key)` 唯一约束保证幂等——
  客户端上传失败后可以无脑重发同一批
"""

from __future__ import annotations

import logging
from datetime import UTC, datetime, timedelta

from sqlalchemy import BigInteger, Date, case, cast, delete, func, literal, select
from sqlalchemy.dialects.postgresql import insert as pg_insert
from sqlalchemy.exc import SQLAlchemyError
from sqlalchemy.ext.asyncio import AsyncSession

from app.errors import (
    DB_UNAVAILABLE,
    INVALID_TIME_RANGE,
    TOO_MANY_ITEMS,
    TRANSACTION_NOT_FOUND,
    AppError,
)
from app.models import Transaction, User
from app.schemas import (
    DIRECTIONS,
    MAX_ITEMS_PER_BATCH,
    ORIGINS,
    SOURCES,
    BatchItem,
    BatchUploadResult,
    RejectedItem,
    SummaryDto,
    TransactionDto,
    TransactionPage,
    TransactionStatsDto,
)
from app.security import now_utc, to_millis

logger = logging.getLogger(__name__)

#: 单笔金额上限（分）= 1 亿元。够用，且能拦住明显异常的解析结果
MAX_AMOUNT_CENTS = 10_000_000_000

#: 发生时间允许范围：早于 now-5 年或晚于 now+24 小时的一律拒绝。
#: 未来方向留 24 小时是给客户端时钟漂移的余量。
_MAX_AGE = timedelta(days=365 * 5)
_MAX_FUTURE = timedelta(hours=24)

#: 列表单页上限（与路由的 Query 约束一致，这里再兜一道）
MAX_LIMIT = 500

_DEFAULT_TITLES = {
    "wechat": "微信",
    "alipay": "支付宝",
    "manual": "手动记账",
    "other": "其他",
}


def _millis_to_dt(ms: int) -> datetime:
    """毫秒时间戳 → UTC datetime。整数运算避免浮点误差。"""
    return datetime.fromtimestamp(ms // 1000, tz=UTC) + timedelta(milliseconds=ms % 1000)


def _range_clause(start_ms: int | None, end_ms: int | None) -> list:
    clauses = []
    if start_ms is not None:
        clauses.append(Transaction.occurred_at >= _millis_to_dt(start_ms))
    if end_ms is not None:
        # end 排他：客户端传"次日 0 点"，就不会有 23:59:59.999 的边界 bug
        clauses.append(Transaction.occurred_at < _millis_to_dt(end_ms))
    return clauses


def _check_range(start_ms: int | None, end_ms: int | None) -> None:
    if start_ms is not None and end_ms is not None and start_ms >= end_ms:
        raise AppError(INVALID_TIME_RANGE)


def _tx_dto(t: Transaction) -> TransactionDto:
    return TransactionDto(
        id=t.id,
        client_key=t.dedup_key,
        amount_cents=t.amount_cents,
        direction=t.direction,
        title=t.title,
        source=t.source,
        source_app=t.source_app,
        note=t.note,
        occurred_at=to_millis(t.occurred_at),
        origin=t.origin,
        raw_text=t.raw_text,
        created_at=to_millis(t.created_at),
    )


# ---------------- 读 ----------------


async def list_transactions(
    db: AsyncSession,
    user: User,
    *,
    start_ms: int | None,
    end_ms: int | None,
    limit: int,
    offset: int,
) -> TransactionPage:
    _check_range(start_ms, end_ms)
    limit = min(max(limit, 1), MAX_LIMIT)

    where = [Transaction.user_id == user.id, *_range_clause(start_ms, end_ms)]
    try:
        total = (
            await db.execute(select(func.count()).select_from(Transaction).where(*where))
        ).scalar_one()
        rows = (
            (
                await db.execute(
                    select(Transaction)
                    .where(*where)
                    .order_by(Transaction.occurred_at.desc(), Transaction.id.desc())
                    .limit(limit)
                    .offset(offset)
                )
            )
            .scalars()
            .all()
        )
    except SQLAlchemyError as exc:
        logger.error("查询记录失败：%s", exc)
        raise AppError(DB_UNAVAILABLE) from exc

    return TransactionPage(
        items=[_tx_dto(t) for t in rows],
        total=int(total),
        limit=limit,
        offset=offset,
        has_more=offset + len(rows) < int(total),
    )


async def summarize(
    db: AsyncSession,
    user: User,
    *,
    start_ms: int | None,
    end_ms: int | None,
) -> SummaryDto:
    _check_range(start_ms, end_ms)

    where = [Transaction.user_id == user.id, *_range_clause(start_ms, end_ms)]
    income = func.coalesce(
        func.sum(
            case((Transaction.direction == "income", Transaction.amount_cents), else_=literal(0, BigInteger))
        ),
        0,
    )
    expense = func.coalesce(
        func.sum(
            case((Transaction.direction == "expense", Transaction.amount_cents), else_=literal(0, BigInteger))
        ),
        0,
    )
    try:
        row = (
            await db.execute(select(income, expense, func.count()).select_from(Transaction).where(*where))
        ).one()
    except SQLAlchemyError as exc:
        logger.error("汇总查询失败：%s", exc)
        raise AppError(DB_UNAVAILABLE) from exc

    income_cents, expense_cents, count = int(row[0]), int(row[1]), int(row[2])
    return SummaryDto(
        income_cents=income_cents,
        expense_cents=expense_cents,
        balance_cents=income_cents - expense_cents,
        count=count,
    )


async def stats(db: AsyncSession, user: User, *, tz_offset_minutes: int) -> TransactionStatsDto:
    """全局统计：总记录数、记账天数、最早一条的时间。

    记账天数按**用户当地日历**切分：`occurred_at` 先转成 UTC 的 naive 时间戳，
    再加时区偏移取日期。直接 `cast(..., Date)` 会按数据库会话时区（UTC）切日，
    UTC+8 的用户晚上 8 点后的记录会被错算到"第二天"。
    """
    #: SQLAlchemy 的 generic func 不支持关键字参数，这里用位置参数：
    #: make_interval(years, months, weeks, days, hours, mins, secs)
    local_dt = func.timezone("UTC", Transaction.occurred_at) + func.make_interval(
        0, 0, 0, 0, 0, tz_offset_minutes
    )
    try:
        row = (
            await db.execute(
                select(
                    func.count(),
                    func.count(func.distinct(cast(local_dt, Date))),
                    func.min(Transaction.occurred_at),
                )
                .select_from(Transaction)
                .where(Transaction.user_id == user.id)
            )
        ).one()
    except SQLAlchemyError as exc:
        logger.error("统计查询失败：%s", exc)
        raise AppError(DB_UNAVAILABLE) from exc

    first = row[2]
    return TransactionStatsDto(
        total_count=int(row[0]),
        active_days=int(row[1]),
        first_occurred_at=to_millis(first) if first is not None else None,
    )


# ---------------- 写 ----------------


def _validate_item(item: BatchItem, *, now: datetime) -> tuple[dict | None, str | None]:
    """逐条校验并规范化。返回 `(入库字段, 拒绝原因)`，绝不抛异常。

    纯函数（不碰数据库），将来加单测也方便。
    """
    if not (0 < item.amount_cents <= MAX_AMOUNT_CENTS):
        return None, "金额不合法"
    if item.direction not in DIRECTIONS:
        return None, "方向不合法"
    if item.source not in SOURCES:
        return None, "来源不合法"

    occurred = _millis_to_dt(item.occurred_at)
    if occurred > now + _MAX_FUTURE:
        return None, "时间晚于允许范围"
    if occurred < now - _MAX_AGE:
        return None, "时间早于允许范围"

    key = item.client_key.strip()[:64]
    title = (item.title or "").strip()[:128]
    if not title:
        title = (item.source_app or "").strip()[:32] or _DEFAULT_TITLES[item.source]

    return (
        {
            "amount_cents": item.amount_cents,
            "direction": item.direction,
            "title": title,
            "source": item.source,
            "source_app": (item.source_app or "").strip()[:32],
            "note": (item.note or "").strip()[:512],
            "dedup_key": key,
            "origin": item.origin if item.origin in ORIGINS else "notification",
            "occurred_at": occurred,
            "raw_text": (item.raw_text or "").strip()[:512],
        },
        None,
    )


async def bulk_upload(db: AsyncSession, user: User, items: list[BatchItem]) -> BatchUploadResult:
    """批量幂等上传。返回各条去向：inserted / duplicated / rejected。"""
    if len(items) > MAX_ITEMS_PER_BATCH:
        raise AppError(TOO_MANY_ITEMS, f"单次最多上传 {MAX_ITEMS_PER_BATCH} 条，请分批发送")

    now = now_utc()
    rows: list[dict] = []
    rejected: list[RejectedItem] = []
    seen: set[str] = set()

    for item in items:
        data, reason = _validate_item(item, now=now)
        if data is None:
            rejected.append(RejectedItem(client_key=item.client_key.strip()[:64], reason=reason or "不合法"))
            continue
        if data["dedup_key"] in seen:
            # 同一批里重复：ON CONFLICT DO NOTHING 会静默跳过，但返回值分不清哪条，
            # 这里先剔出来，让客户端能看清批内容有重复
            rejected.append(RejectedItem(client_key=data["dedup_key"], reason="批内重复"))
            continue
        seen.add(data["dedup_key"])
        rows.append({"user_id": user.id, **data})

    if not rows:
        return BatchUploadResult(
            received=len(items), inserted=0, duplicated=0, rejected=rejected
        )

    stmt = (
        pg_insert(Transaction)
        .values(rows)
        .on_conflict_do_nothing(index_elements=["user_id", "dedup_key"])
        .returning(Transaction.dedup_key)
    )
    try:
        inserted_keys = set((await db.execute(stmt)).scalars().all())
        await db.commit()
    except SQLAlchemyError as exc:
        await db.rollback()
        logger.error("批量写入记录失败：%s", exc)
        raise AppError(DB_UNAVAILABLE) from exc

    # DO NOTHING 而不是 DO UPDATE：通知补传是"同一事实的重放"，不是更新；
    # 且同一语句里出现重复行时 DO UPDATE 会直接报错
    return BatchUploadResult(
        received=len(items),
        inserted=len(inserted_keys),
        duplicated=len(rows) - len(inserted_keys),
        rejected=rejected,
    )


async def delete_transaction(db: AsyncSession, user: User, tx_id: int) -> None:
    try:
        result = await db.execute(
            delete(Transaction).where(Transaction.id == tx_id, Transaction.user_id == user.id)
        )
        await db.commit()
    except SQLAlchemyError as exc:
        await db.rollback()
        logger.error("删除记录失败：%s", exc)
        raise AppError(DB_UNAVAILABLE) from exc

    if (result.rowcount or 0) == 0:
        # 不区分"不存在"与"别人的"——不泄露他人记录是否存在
        raise AppError(TRANSACTION_NOT_FOUND)