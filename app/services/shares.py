"""«Поделиться»: ссылка хранит снимок дуа или поминания, импорт создаёт копию в аккаунте получателя."""

import secrets
import uuid

from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.config import settings
from app.models import Dua, Sequence, Share, User, Zikr, now_ms
from app.schemas import ImportOut, SharedDua, SharedSequence, SharedSequenceItem, SharedZikr, ShareOut
from app.services.sync import lock_user, next_seq


class NotFound(LookupError):
    pass


# Без похожих знаков: 0/O, 1/I/L. 31^7 ≈ 27 млрд вариантов.
CODE_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
CODE_LENGTH = 7


def new_code() -> str:
    return "".join(secrets.choice(CODE_ALPHABET) for _ in range(CODE_LENGTH))


def normalize(token: str) -> str:
    """Код вводят как угодно: строчными, с пробелами или дефисом. Старые длинные токены — как есть."""
    compact = "".join(ch for ch in token.strip() if ch not in " -")
    return compact.upper() if len(compact) == CODE_LENGTH else token.strip()


def share_out(share: Share) -> ShareOut:
    return ShareOut(
        code=share.token,
        token=share.token,
        kind=share.kind,
        item_id=share.item_id,
        title=share.title,
        url=f"{settings.public_url.rstrip('/')}/shares/{share.token}",
        imports=share.imports,
        created_at=share.created_at,
    )


async def _alive(db: AsyncSession, model, user: User, item_id: str):
    row = await db.get(model, (user.id, item_id))
    if row is None or row.deleted_at is not None:
        raise NotFound
    return row


async def create(db: AsyncSession, user: User, kind: str, item_id: str) -> Share:
    if kind == "dua":
        dua = await _alive(db, Dua, user, item_id)
        title = dua.title
        payload = SharedDua.model_validate(dua).model_dump()
    elif kind == "zikr":
        zikr = await _alive(db, Zikr, user, item_id)
        title = zikr.title
        payload = SharedZikr.model_validate(zikr).model_dump()
    else:
        seq = await _alive(db, Sequence, user, item_id)
        title = seq.name
        ids = [i["zikr_id"] for i in seq.items]
        rows = await db.scalars(select(Zikr).where(Zikr.user_id == user.id, Zikr.id.in_(ids)))
        by_id = {z.id: z for z in rows if z.deleted_at is None}
        items = [
            SharedSequenceItem(zikr=SharedZikr.model_validate(by_id[i["zikr_id"]]), target=i.get("target"))
            for i in seq.items
            if i["zikr_id"] in by_id
        ]
        payload = SharedSequence(name=seq.name, items=items).model_dump()

    # Уже делились этим — тот же код, содержимое обновляется.
    existing = await db.scalar(
        select(Share).where(
            Share.user_id == user.id, Share.kind == kind, Share.item_id == item_id, Share.revoked_at.is_(None)
        )
    )
    if existing is not None:
        existing.title = title
        existing.payload = payload
        await db.commit()
        return existing

    code = new_code()
    while await db.get(Share, code) is not None:
        code = new_code()
    share = Share(
        token=code,
        user_id=user.id,
        kind=kind,
        item_id=item_id,
        title=title,
        payload=payload,
        imports=0,
        created_at=now_ms(),
    )
    db.add(share)
    await db.commit()
    return share


async def get_live(db: AsyncSession, token: str) -> Share:
    share = await db.get(Share, normalize(token))
    if share is None or share.revoked_at is not None:
        raise NotFound
    return share


async def import_share(db: AsyncSession, user: User, token: str) -> ImportOut:
    share = await get_live(db, token)
    user = await lock_user(db, user)
    now = now_ms()

    def stamp(row):
        row.user_id = user.id
        row.created_at = now
        row.updated_at = now
        row.seq = next_seq(user)
        db.add(row)
        return row

    zikr_ids: list[str] = []
    # Такой же зикр у получателя уже есть — взять его, а не плодить копии.
    mine = await db.scalars(select(Zikr).where(Zikr.user_id == user.id, Zikr.deleted_at.is_(None)))
    known = {(z.title, z.text): z.id for z in mine}
    if share.kind == "dua":
        dua = SharedDua.model_validate(share.payload)
        item_id = stamp(Dua(id=str(uuid.uuid4()), **dua.model_dump())).id
    elif share.kind == "zikr":
        z = SharedZikr.model_validate(share.payload)
        key = (z.title, z.text)
        if key not in known:
            known[key] = stamp(Zikr(id=str(uuid.uuid4()), **z.model_dump())).id
        item_id = known[key]
        zikr_ids.append(item_id)
    else:
        seq = SharedSequence.model_validate(share.payload)
        items = []
        for it in seq.items:
            key = (it.zikr.title, it.zikr.text)
            if key not in known:
                known[key] = stamp(Zikr(id=str(uuid.uuid4()), **it.zikr.model_dump())).id
            zikr_ids.append(known[key])
            items.append({"zikr_id": known[key], "target": it.target})
        item_id = stamp(Sequence(id=str(uuid.uuid4()), name=seq.name, items=items)).id

    share.imports += 1
    cursor = user.change_seq
    await db.commit()
    return ImportOut(kind=share.kind, item_id=item_id, zikr_ids=zikr_ids, cursor=cursor)
