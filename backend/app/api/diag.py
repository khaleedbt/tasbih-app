"""Журнал диагностики с телефона: раз в сутки телефон присылает новые строки своего diag.log.

Тело — текст журнала (UTF-8), сжатый gzip, `Content-Type: application/gzip`. Хранится сжатым, 30 дней.
"""

import gzip
import zlib
from typing import Annotated

from fastapi import APIRouter, HTTPException, Query, Request, status
from fastapi.responses import Response
from sqlalchemy import delete, select

from app.models import DiagLog, now_ms
from app.schemas import ApiModel
from app.security import CurrentUser, Db

router = APIRouter(prefix="/diag", tags=["Журнал"])

MAX_COMPRESSED = 5 * 1024 * 1024
MAX_TEXT = 64 * 1024 * 1024
KEEP_MS = 30 * 24 * 3600 * 1000


class DiagLogOut(ApiModel):
    id: int
    received_at: int
    from_ms: int | None
    to_ms: int | None
    device: str | None
    app_version: str | None
    lines: int
    size: int


def _gunzip(data: bytes) -> bytes:
    """Распаковать, не давая «gzip-бомбе» занять память."""
    d = zlib.decompressobj(16 + zlib.MAX_WBITS)
    try:
        out = d.decompress(data, MAX_TEXT + 1)
    except zlib.error:
        raise HTTPException(status.HTTP_400_BAD_REQUEST, "Журнал должен быть сжат gzip") from None
    if len(out) > MAX_TEXT or d.unconsumed_tail:
        raise HTTPException(status.HTTP_413_CONTENT_TOO_LARGE, "Журнал слишком большой")
    return out


@router.post("/logs", status_code=status.HTTP_201_CREATED, summary="Прислать журнал (gzip)")
async def upload(
    request: Request,
    user: CurrentUser,
    db: Db,
    device: Annotated[str | None, Query(max_length=100)] = None,
    app_version: Annotated[str | None, Query(alias="appVersion", max_length=32)] = None,
    from_ms: Annotated[int | None, Query(alias="fromMs", ge=0)] = None,
    to_ms: Annotated[int | None, Query(alias="toMs", ge=0)] = None,
) -> DiagLogOut:
    data = await request.body()
    if len(data) > MAX_COMPRESSED:
        raise HTTPException(status.HTTP_413_CONTENT_TOO_LARGE, "Журнал слишком большой")
    text = _gunzip(data)
    now = now_ms()
    await db.execute(delete(DiagLog).where(DiagLog.user_id == user.id, DiagLog.received_at < now - KEEP_MS))
    row = DiagLog(
        user_id=user.id, received_at=now, from_ms=from_ms, to_ms=to_ms, device=device, app_version=app_version,
        lines=text.count(b"\n"), size=len(text), data=data,
    )
    db.add(row)
    await db.commit()
    return DiagLogOut.model_validate(row)


@router.get("/logs", summary="Мои журналы")
async def list_logs(user: CurrentUser, db: Db) -> list[DiagLogOut]:
    rows = await db.scalars(select(DiagLog).where(DiagLog.user_id == user.id).order_by(DiagLog.received_at.desc()))
    return [DiagLogOut.model_validate(r) for r in rows]


@router.get("/logs/{log_id}", summary="Текст журнала", response_class=Response)
async def get_log(log_id: int, user: CurrentUser, db: Db) -> Response:
    row = await db.get(DiagLog, log_id)
    if row is None or row.user_id != user.id:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Нет такой записи")
    return Response(gzip.decompress(row.data), media_type="text/plain; charset=utf-8")
