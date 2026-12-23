"""Таблицы. Время везде — миллисекунды UTC, как в приложении.

Синхронизируемые записи принадлежат пользователю, их id задаёт телефон (UUID), поэтому ключ — (user_id, id).
Каждое изменение получает номер [seq] из счётчика пользователя: по нему телефон забирает «всё после курсора».
Удаление мягкое — deleted_at, чтобы удаление дошло до других устройств.
"""

import time
from typing import Any

from sqlalchemy import JSON, BigInteger, Boolean, ForeignKey, Index, Integer, LargeBinary, String, Text
from sqlalchemy.orm import Mapped, declared_attr, mapped_column

from app.database import Base


def now_ms() -> int:
    return int(time.time() * 1000)


class User(Base):
    __tablename__ = "user"

    id: Mapped[int] = mapped_column(Integer, primary_key=True)
    # Хранится в нижнем регистре: «Ali» и «ali» — один пользователь.
    username: Mapped[str] = mapped_column(String(32), unique=True, index=True)
    password_hash: Mapped[str] = mapped_column(String(100))
    # Растёт при смене пароля — старые токены перестают действовать.
    token_version: Mapped[int] = mapped_column(Integer, default=0)
    # Последний выданный номер изменения.
    change_seq: Mapped[int] = mapped_column(BigInteger, default=0)
    created_at: Mapped[int] = mapped_column(BigInteger, default=now_ms)
    # Аккаунт без регистрации: имя и секрет придумал телефон. Имя и пароль можно задать позже (/auth/claim).
    is_guest: Mapped[bool] = mapped_column(Boolean, default=False, server_default="0")


class Synced:
    user_id: Mapped[int] = mapped_column(ForeignKey("user.id", ondelete="CASCADE"), primary_key=True)
    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    created_at: Mapped[int] = mapped_column(BigInteger)
    updated_at: Mapped[int] = mapped_column(BigInteger)
    deleted_at: Mapped[int | None] = mapped_column(BigInteger, nullable=True)
    seq: Mapped[int] = mapped_column(BigInteger)

    @declared_attr.directive
    def __table_args__(cls):
        return (Index(f"ix_{cls.__tablename__}_user_seq", "user_id", "seq"),)


class Zikr(Synced, Base):
    __tablename__ = "zikr"

    title: Mapped[str] = mapped_column(String(200))
    text: Mapped[str] = mapped_column(Text)
    transliteration: Mapped[str | None] = mapped_column(Text, nullable=True)
    default_target: Mapped[int] = mapped_column(Integer)


class Dua(Synced, Base):
    __tablename__ = "dua"

    title: Mapped[str] = mapped_column(String(200))
    text: Mapped[str] = mapped_column(Text)
    transliteration: Mapped[str | None] = mapped_column(Text, nullable=True)
    translation: Mapped[str | None] = mapped_column(Text, nullable=True)
    source: Mapped[str | None] = mapped_column(String(500), nullable=True)
    note: Mapped[str | None] = mapped_column(Text, nullable=True)


class Sequence(Synced, Base):
    """Поминание: зикры по порядку. items — [{zikrId, target}]."""

    __tablename__ = "sequence"

    name: Mapped[str] = mapped_column(String(200))
    items: Mapped[list[dict[str, Any]]] = mapped_column(JSON, default=list)


class MemorizeItem(Synced, Base):
    __tablename__ = "memorize_item"

    label: Mapped[str] = mapped_column(String(200))
    repetitions: Mapped[int] = mapped_column(Integer)
    completions: Mapped[int] = mapped_column(Integer, default=0)
    last_done_at: Mapped[int | None] = mapped_column(BigInteger, nullable=True)
    surah: Mapped[int | None] = mapped_column(Integer, nullable=True)
    ayah_from: Mapped[int | None] = mapped_column(Integer, nullable=True)
    ayah_to: Mapped[int | None] = mapped_column(Integer, nullable=True)
    per_ayah: Mapped[bool] = mapped_column(Boolean, default=False)


class Session(Synced, Base):
    """Занятие из истории: зикр, поминание или заучивание. items — снимок пунктов с их счётом."""

    __tablename__ = "session"

    # Поминание (для зикра) или запись заучивания (для MEMORIZE).
    sequence_id: Mapped[str | None] = mapped_column(String(64), nullable=True)
    kind: Mapped[str] = mapped_column(String(16))
    title: Mapped[str] = mapped_column(String(200))
    status: Mapped[str] = mapped_column(String(16))
    current_index: Mapped[int] = mapped_column(Integer, default=0)
    started_at: Mapped[int] = mapped_column(BigInteger, index=True)
    finished_at: Mapped[int | None] = mapped_column(BigInteger, nullable=True)
    items: Mapped[list[dict[str, Any]]] = mapped_column(JSON, default=list)


class RingDay(Synced, Base):
    """Нажатия на кольце за день. id — местная дата yyyy-MM-dd."""

    __tablename__ = "ring_day"

    taps: Mapped[int] = mapped_column(Integer, default=0)
    offline_taps: Mapped[int] = mapped_column(Integer, default=0)


class RingSettings(Base):
    """Настройки кольца — одна запись на пользователя. Координат здесь нет намеренно."""

    __tablename__ = "ring_settings"

    user_id: Mapped[int] = mapped_column(ForeignKey("user.id", ondelete="CASCADE"), primary_key=True)
    data: Mapped[dict[str, Any]] = mapped_column(JSON)
    updated_at: Mapped[int] = mapped_column(BigInteger)


class Share(Base):
    """Ссылка «Поделиться»: снимок дуа или поминания на момент публикации."""

    __tablename__ = "share"

    token: Mapped[str] = mapped_column(String(32), primary_key=True)
    user_id: Mapped[int] = mapped_column(ForeignKey("user.id", ondelete="CASCADE"), index=True)
    kind: Mapped[str] = mapped_column(String(16))
    item_id: Mapped[str] = mapped_column(String(64))
    title: Mapped[str] = mapped_column(String(200))
    payload: Mapped[dict[str, Any]] = mapped_column(JSON)
    imports: Mapped[int] = mapped_column(Integer, default=0)
    created_at: Mapped[int] = mapped_column(BigInteger, default=now_ms)
    revoked_at: Mapped[int | None] = mapped_column(BigInteger, nullable=True)


class DiagLog(Base):
    """Журнал диагностики с телефона (раз в сутки): строки файла diag.log за период, сжатые gzip.

    Координаты телефон вырезает до отправки. Хранится 30 дней.
    """

    __tablename__ = "diag_log"

    id: Mapped[int] = mapped_column(Integer, primary_key=True)
    user_id: Mapped[int] = mapped_column(ForeignKey("user.id", ondelete="CASCADE"), index=True)
    received_at: Mapped[int] = mapped_column(BigInteger, default=now_ms, index=True)
    # Время первой и последней строки журнала.
    from_ms: Mapped[int | None] = mapped_column(BigInteger, nullable=True)
    to_ms: Mapped[int | None] = mapped_column(BigInteger, nullable=True)
    device: Mapped[str | None] = mapped_column(String(100), nullable=True)
    app_version: Mapped[str | None] = mapped_column(String(32), nullable=True)
    lines: Mapped[int] = mapped_column(Integer, default=0)
    size: Mapped[int] = mapped_column(Integer, default=0)
    data: Mapped[bytes] = mapped_column(LargeBinary)


SYNCED_MODELS: list[type[Synced]] = [Zikr, Dua, Sequence, MemorizeItem, Session, RingDay]
