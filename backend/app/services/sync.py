"""Синхронизация: телефон отправляет изменённое и забирает всё, что изменилось после его курсора.

Правило слияния то же, что в приложении (MemorizeMerge): побеждает более позднее updatedAt, при равенстве — сервер.
"""

from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.config import settings
from app.models import Dua, MemorizeItem, RingDay, Sequence, Session, Synced, User, Zikr
from app.schemas import (
    DuaDto,
    MemorizeDto,
    RingDayDto,
    SequenceDto,
    SessionDto,
    SyncChanges,
    SyncedDto,
    SyncIn,
    SyncOut,
    ZikrDto,
)

# Имя коллекции в SyncChanges → таблица и схема.
COLLECTIONS: dict[str, tuple[type[Synced], type[SyncedDto]]] = {
    "zikrs": (Zikr, ZikrDto),
    "duas": (Dua, DuaDto),
    "sequences": (Sequence, SequenceDto),
    "memorize": (MemorizeItem, MemorizeDto),
    "sessions": (Session, SessionDto),
    "ring_days": (RingDay, RingDayDto),
}


COLLECTION_BY_ALIAS = {SyncChanges.model_fields[name].alias: name for name in COLLECTIONS}


class TooManyChanges(ValueError):
    pass


async def lock_user(db: AsyncSession, user: User) -> User:
    """Блокирует строку пользователя до конца транзакции: номера изменений выдаются по очереди."""
    return await db.get(User, user.id, with_for_update=True, populate_existing=True)


def next_seq(user: User) -> int:
    user.change_seq += 1
    return user.change_seq


def apply_dto(db: AsyncSession, user: User, model: type[Synced], dto: SyncedDto, row: Synced | None) -> Synced:
    data = dto.model_dump()
    if row is None:
        row = model(user_id=user.id, **data)
        db.add(row)
    else:
        for key, value in data.items():
            setattr(row, key, value)
    row.seq = next_seq(user)
    return row


async def sync(db: AsyncSession, user: User, req: SyncIn) -> SyncOut:
    if req.changes.total() + len(req.deletions) > settings.sync_max_push:
        raise TooManyChanges(f"Не больше {settings.sync_max_push} записей за запрос")

    user = await lock_user(db, user)
    since = req.since or 0
    accepted: dict[str, set[str]] = {}
    rejected: dict[str, set[str]] = {}

    # 1. Принять изменения телефона.
    for name, (model, _) in COLLECTIONS.items():
        incoming: list[SyncedDto] = getattr(req.changes, name)
        if not incoming:
            continue
        ids = {dto.id for dto in incoming}
        rows = await db.scalars(select(model).where(model.user_id == user.id, model.id.in_(ids)))
        existing = {row.id: row for row in rows}
        for dto in sorted(incoming, key=lambda d: d.updated_at):
            row = existing.get(dto.id)
            if row is not None and row.updated_at >= dto.updated_at:
                # Если эта же версия уже пришла раньше — это повтор, а не конфликт.
                if row.updated_at != dto.updated_at or dto.id not in accepted.get(name, set()):
                    rejected.setdefault(name, set()).add(dto.id)
                continue
            existing[dto.id] = apply_dto(db, user, model, dto, row)
            accepted.setdefault(name, set()).add(dto.id)
            rejected.get(name, set()).discard(dto.id)
    # Удаления по id: применяются, если на сервере нет изменения позже удаления.
    for d in req.deletions:
        name = COLLECTION_BY_ALIAS[d.collection]
        model, _ = COLLECTIONS[name]
        row = await db.get(model, (user.id, d.id))
        if row is None or row.deleted_at is not None:
            continue
        if row.updated_at > d.deleted_at:
            rejected.setdefault(name, set()).add(d.id)
            continue
        row.deleted_at = d.deleted_at
        row.updated_at = d.deleted_at
        row.seq = next_seq(user)
        accepted.setdefault(name, set()).add(d.id)
        rejected.get(name, set()).discard(d.id)
    await db.flush()

    # 2. Отдать изменения после курсора — постранично по seq.
    page = settings.sync_page_size
    fetched: dict[str, list[Synced]] = {}
    limit_seq: int | None = None
    for name, (model, _) in COLLECTIONS.items():
        query = select(model).where(model.user_id == user.id, model.seq > since)
        if since == 0:
            query = query.where(model.deleted_at.is_(None))
        rows = list(await db.scalars(query.order_by(model.seq).limit(page + 1)))
        if len(rows) > page:
            rows = rows[:page]
            # Эта коллекция не уместилась: курсор не может уйти дальше её последней записи.
            limit_seq = rows[-1].seq if limit_seq is None else min(limit_seq, rows[-1].seq)
        fetched[name] = rows

    cursor = user.change_seq if limit_seq is None else limit_seq
    out = SyncChanges()
    for name, (model, dto_type) in COLLECTIONS.items():
        rows = [r for r in fetched[name] if r.seq <= cursor]
        sent = {r.id for r in rows}
        # Отклонённые записи — вернуть серверную версию, даже если она старше курсора.
        stale = rejected.get(name, set()) - sent
        if stale:
            rows += list(await db.scalars(select(model).where(model.user_id == user.id, model.id.in_(stale))))
        # Только что принятое телефон уже знает — не гонять обратно.
        mine = accepted.get(name, set())
        setattr(out, name, [dto_type.model_validate(r) for r in rows if r.id not in mine])

    await db.commit()
    return SyncOut(
        cursor=cursor,
        has_more=limit_seq is not None,
        changes=out,
        rejected=sorted(i for ids in rejected.values() for i in ids),
    )
