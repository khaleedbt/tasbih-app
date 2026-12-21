from datetime import date, datetime
from typing import Annotated
from zoneinfo import ZoneInfo, ZoneInfoNotFoundError

from fastapi import APIRouter, Depends, HTTPException, Query, status
from sqlalchemy import select

from app.ratelimit import share_lookup
from app.models import RingSettings, Share, User, now_ms
from app.schemas import (
    DuaDto,
    ImportOut,
    MemorizeDto,
    RingDayDto,
    RingSettingsIn,
    RingSettingsOut,
    SequenceDto,
    SessionDto,
    ShareCreate,
    SharedOut,
    ShareOut,
    SyncIn,
    SyncOut,
    WeeklyStats,
    ZikrDto,
)
from app.security import CurrentUser, Db
from app.services import shares, stats
from app.services.sync import COLLECTIONS, TooManyChanges, sync

router = APIRouter()

# ---------- Синхронизация ----------


@router.post("/sync", tags=["Синхронизация"], summary="Отправить изменения и получить новые")
async def sync_all(body: SyncIn, user: CurrentUser, db: Db) -> SyncOut:
    try:
        return await sync(db, user, body)
    except TooManyChanges as e:
        raise HTTPException(status.HTTP_413_CONTENT_TOO_LARGE, str(e)) from None


# ---------- Чтение списков (для сайта и проверки; телефон пользуется /sync) ----------


def _list_route(path: str, collection: str, dto, summary: str):
    model, _ = COLLECTIONS[collection]

    async def handler(user: CurrentUser, db: Db) -> list[dto]:
        rows = await db.scalars(
            select(model).where(model.user_id == user.id, model.deleted_at.is_(None)).order_by(model.created_at)
        )
        return [dto.model_validate(r) for r in rows]

    router.add_api_route(path, handler, methods=["GET"], tags=["Мои данные"], summary=summary)


_list_route("/zikrs", "zikrs", ZikrDto, "Мои зикры")
_list_route("/duas", "duas", DuaDto, "Мои дуа")
_list_route("/sequences", "sequences", SequenceDto, "Поминания")
_list_route("/memorize", "memorize", MemorizeDto, "Заучивание")
_list_route("/ring/days", "ring_days", RingDayDto, "Нажатия на кольце по дням")


@router.get("/sessions", tags=["Мои данные"], summary="История занятий")
async def sessions(
    user: CurrentUser,
    db: Db,
    from_ms: Annotated[int | None, Query(alias="from", ge=0)] = None,
    to_ms: Annotated[int | None, Query(alias="to", ge=0)] = None,
    limit: Annotated[int, Query(ge=1, le=1000)] = 200,
) -> list[SessionDto]:
    model, _ = COLLECTIONS["sessions"]
    q = select(model).where(model.user_id == user.id, model.deleted_at.is_(None))
    if from_ms is not None:
        q = q.where(model.started_at >= from_ms)
    if to_ms is not None:
        q = q.where(model.started_at < to_ms)
    rows = await db.scalars(q.order_by(model.started_at.desc()).limit(limit))
    return [SessionDto.model_validate(r) for r in rows]


# ---------- Настройки кольца ----------


@router.get("/ring/settings", tags=["Кольцо"], summary="Настройки кольца")
async def get_ring_settings(user: CurrentUser, db: Db) -> RingSettingsOut:
    row = await db.get(RingSettings, user.id)
    if row is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Настройки ещё не сохранены")
    return RingSettingsOut(settings=row.data, updated_at=row.updated_at)


@router.put("/ring/settings", tags=["Кольцо"], summary="Сохранить настройки кольца (побеждает более позднее)")
async def put_ring_settings(body: RingSettingsIn, user: CurrentUser, db: Db) -> RingSettingsOut:
    row = await db.get(RingSettings, user.id, with_for_update=True)
    if row is not None and row.updated_at >= body.updated_at:
        return RingSettingsOut(settings=row.data, updated_at=row.updated_at, accepted=False)
    data = body.settings.model_dump(mode="json", by_alias=True, exclude_none=True)
    if row is None:
        db.add(RingSettings(user_id=user.id, data=data, updated_at=body.updated_at))
    else:
        row.data = data
        row.updated_at = body.updated_at
    await db.commit()
    return RingSettingsOut(settings=body.settings, updated_at=body.updated_at)


# ---------- Поделиться ----------


@router.post("/shares", status_code=status.HTTP_201_CREATED, tags=["Поделиться"], summary="Создать ссылку")
async def create_share(body: ShareCreate, user: CurrentUser, db: Db) -> ShareOut:
    try:
        return shares.share_out(await shares.create(db, user, body.kind, body.item_id))
    except shares.NotFound:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Нет такой записи") from None


@router.get("/shares", tags=["Поделиться"], summary="Мои ссылки")
async def my_shares(user: CurrentUser, db: Db) -> list[ShareOut]:
    rows = await db.scalars(
        select(Share).where(Share.user_id == user.id, Share.revoked_at.is_(None)).order_by(Share.created_at.desc())
    )
    return [shares.share_out(s) for s in rows]


@router.get(
    "/shares/{token}", tags=["Поделиться"], summary="Открыть по коду (без входа)", dependencies=[Depends(share_lookup)]
)
async def open_share(token: str, db: Db) -> SharedOut:
    try:
        share = await shares.get_live(db, token)
    except shares.NotFound:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Код не найден") from None
    author = await db.get(User, share.user_id)
    return SharedOut(
        kind=share.kind,
        title=share.title,
        author=author.username,
        created_at=share.created_at,
        **{share.kind: share.payload},
    )


@router.post(
    "/shares/{token}/import", tags=["Поделиться"], summary="Добавить себе по коду", dependencies=[Depends(share_lookup)]
)
async def import_share(token: str, user: CurrentUser, db: Db) -> ImportOut:
    try:
        return await shares.import_share(db, user, token)
    except shares.NotFound:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Код не найден") from None


@router.delete("/shares/{token}", status_code=status.HTTP_204_NO_CONTENT, tags=["Поделиться"], summary="Отозвать")
async def revoke_share(token: str, user: CurrentUser, db: Db) -> None:
    share = await db.get(Share, token)
    if share is None or share.user_id != user.id or share.revoked_at is not None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Ссылка не найдена")
    share.revoked_at = now_ms()
    await db.commit()


# ---------- Статистика ----------


@router.get("/stats/weekly", tags=["Статистика"], summary="Неделя: по дням, заданиям, зикрам и заучиванию")
async def weekly_stats(
    user: CurrentUser,
    db: Db,
    tz: Annotated[str, Query(description="Часовой пояс IANA, например Asia/Damascus")] = "UTC",
    week_start: Annotated[
        date | None, Query(alias="weekStart", description="Любой день недели; по умолчанию текущая")
    ] = None,
) -> WeeklyStats:
    try:
        zone = ZoneInfo(tz)
    except (ZoneInfoNotFoundError, ValueError):
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "Неизвестный часовой пояс") from None
    day = week_start or datetime.now(zone).date()
    return await stats.weekly(db, user, stats.week_start_of(day), zone)
