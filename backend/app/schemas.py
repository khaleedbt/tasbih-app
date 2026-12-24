"""Схемы обмена. В JSON поля в camelCase — как в Kotlin-классах приложения; время — мс UTC."""

import re
from typing import Annotated, Literal

from pydantic import BaseModel, ConfigDict, Field, field_validator, model_validator
from pydantic.alias_generators import to_camel


class ApiModel(BaseModel):
    model_config = ConfigDict(alias_generator=to_camel, populate_by_name=True, from_attributes=True)


Id = Annotated[str, Field(min_length=1, max_length=64)]
Ms = Annotated[int, Field(ge=0)]
Title = Annotated[str, Field(min_length=1, max_length=200)]
LongText = Annotated[str, Field(max_length=20_000)]
Count = Annotated[int, Field(ge=0, le=100_000_000)]

# ---------- Авторизация ----------

USERNAME_RE = re.compile(r"^[a-zA-Z0-9_.-]{3,32}$")


class Credentials(ApiModel):
    username: str
    password: str = Field(min_length=8)

    @field_validator("username")
    @classmethod
    def _username(cls, v: str) -> str:
        if not USERNAME_RE.match(v):
            raise ValueError("3–32 символа: латиница, цифры, _ . -")
        return v.lower()

    @field_validator("password")
    @classmethod
    def _password(cls, v: str) -> str:
        # bcrypt учитывает только первые 72 байта.
        if len(v.encode()) > 72:
            raise ValueError("Пароль длиннее 72 байт")
        return v


class LoginIn(ApiModel):
    username: str
    password: str

    @field_validator("username")
    @classmethod
    def _lower(cls, v: str) -> str:
        return v.strip().lower()


class UserOut(ApiModel):
    id: int
    username: str
    created_at: int
    # true — вход без регистрации.
    guest: bool = Field(validation_alias="is_guest", default=False)


class TokenOut(ApiModel):
    access_token: str
    token_type: str = "bearer"
    expires_at: int
    user: UserOut


class GuestTokenOut(TokenOut):
    # Секрет для входа в гостевой аккаунт. Хранится только на телефоне; показывается один раз.
    secret: str


class PasswordChange(ApiModel):
    current_password: str
    new_password: str = Field(min_length=8)

    @field_validator("new_password")
    @classmethod
    def _len(cls, v: str) -> str:
        if len(v.encode()) > 72:
            raise ValueError("Пароль длиннее 72 байт")
        return v


class PasswordConfirm(ApiModel):
    password: str


# ---------- Синхронизируемые записи ----------


class SyncedDto(ApiModel):
    id: Id
    created_at: Ms
    updated_at: Ms
    deleted_at: Ms | None = None


class ZikrDto(SyncedDto):
    title: Title
    text: LongText
    transliteration: LongText | None = None
    default_target: int = Field(ge=1, le=1_000_000)


class DuaDto(SyncedDto):
    title: Title
    text: LongText
    transliteration: LongText | None = None
    translation: LongText | None = None
    source: str | None = Field(default=None, max_length=500)
    note: LongText | None = None


class SequenceItemDto(ApiModel):
    zikr_id: Id
    # null — цель берётся из зикра.
    target: int | None = Field(default=None, ge=1, le=1_000_000)


class SequenceDto(SyncedDto):
    name: Title
    items: list[SequenceItemDto] = Field(default_factory=list, max_length=500)


class MemorizeDto(SyncedDto):
    label: Title
    repetitions: int = Field(ge=1, le=10_000)
    completions: Count = 0
    last_done_at: Ms | None = None
    surah: int | None = Field(default=None, ge=1, le=114)
    ayah_from: int | None = Field(default=None, ge=1, le=286)
    ayah_to: int | None = Field(default=None, ge=1, le=286)
    per_ayah: bool = False


SessionKind = Literal["ZIKR", "MEMORIZE"]
SessionStatus = Literal["ACTIVE", "PAUSED", "COMPLETED", "STOPPED"]


class SessionItemDto(ApiModel):
    position: int = Field(ge=0)
    zikr_id: Id | None = None
    title: Title
    text: LongText = ""
    transliteration: LongText | None = None
    target: Count
    counted: Count
    completed_at: Ms | None = None
    surah: int | None = Field(default=None, ge=1, le=114)
    ayah: int | None = Field(default=None, ge=1, le=286)


class SessionDto(SyncedDto):
    sequence_id: Id | None = None
    kind: SessionKind = "ZIKR"
    title: Title
    status: SessionStatus
    current_index: int = Field(default=0, ge=0)
    started_at: Ms
    finished_at: Ms | None = None
    items: list[SessionItemDto] = Field(default_factory=list, max_length=500)


class RingDayDto(SyncedDto):
    # Местная дата дня.
    id: str = Field(pattern=r"^\d{4}-\d{2}-\d{2}$")
    taps: Count = 0
    offline_taps: Count = 0


class SyncChanges(ApiModel):
    zikrs: list[ZikrDto] = Field(default_factory=list)
    duas: list[DuaDto] = Field(default_factory=list)
    sequences: list[SequenceDto] = Field(default_factory=list)
    memorize: list[MemorizeDto] = Field(default_factory=list)
    sessions: list[SessionDto] = Field(default_factory=list)
    ring_days: list[RingDayDto] = Field(default_factory=list)

    def total(self) -> int:
        return sum(len(getattr(self, name)) for name in type(self).model_fields)


Collection = Literal["zikrs", "duas", "sequences", "memorize", "sessions", "ringDays"]


class Deletion(ApiModel):
    """Удаление записи, которой на телефоне уже нет: прислать её целиком он не может."""

    collection: Collection
    id: Id
    deleted_at: Ms


class SyncIn(ApiModel):
    # Курсор из прошлого ответа; null — первая синхронизация, придёт всё без удалённых.
    since: int | None = Field(default=None, ge=0)
    changes: SyncChanges = Field(default_factory=SyncChanges)
    deletions: list[Deletion] = Field(default_factory=list)


class SyncOut(ApiModel):
    cursor: int
    # true — пришла не вся история: повторить запрос с новым курсором.
    has_more: bool
    changes: SyncChanges
    # Записи, которые не приняты: на сервере версия новее (она есть в changes).
    rejected: list[str]


# ---------- Настройки кольца ----------

HHMM = Annotated[str, Field(pattern=r"^([01]\d|2[0-3]):[0-5]\d$")]


class ZikrReminder(ApiModel):
    model_config = ConfigDict(extra="forbid")

    # 0 — выключено.
    minutes: int = Field(ge=0, le=1440)
    from_: HHMM = Field(alias="from")
    to: HHMM


class PrayerSettings(ApiModel):
    model_config = ConfigDict(extra="forbid")

    enabled: bool
    # Номер метода расчёта, как в приложении.
    method: int = Field(ge=0, le=100)
    hanafi_asr: bool = False


class RingSettingsData(ApiModel):
    """Настройки кольца. Лишние поля отклоняются — в том числе координаты: место остаётся на телефоне."""

    model_config = ConfigDict(extra="forbid")

    goal: int | None = Field(default=None, ge=1, le=1_000_000)
    screen_off_time: int | None = Field(default=None, ge=1, le=600)
    screen_flipped: bool | None = None
    keep_screen_on: bool | None = None
    auto_reconnect: bool | None = None
    zikr_reminder: ZikrReminder | None = None
    prayer: PrayerSettings | None = None


class RingSettingsIn(ApiModel):
    model_config = ConfigDict(extra="forbid")

    settings: RingSettingsData
    updated_at: Ms


class RingSettingsOut(RingSettingsIn):
    # false — на сервере были настройки новее, они и вернулись.
    accepted: bool = True


# ---------- Поделиться ----------

# zikr — отдельный зикр, sequence — поминание (группа зикров), dua — дуа.
ShareKind = Literal["dua", "sequence", "zikr"]


class ShareCreate(ApiModel):
    kind: ShareKind
    item_id: Id


class ShareOut(ApiModel):
    # Код из 7 знаков: его диктуют или копируют получателю.
    code: str
    token: str
    kind: ShareKind
    item_id: str
    title: str
    url: str
    imports: int
    created_at: int


class SharedZikr(ApiModel):
    title: str
    text: str
    transliteration: str | None = None
    default_target: int


class SharedSequenceItem(ApiModel):
    zikr: SharedZikr
    target: int | None = None


class SharedSequence(ApiModel):
    name: str
    items: list[SharedSequenceItem]


class SharedDua(ApiModel):
    title: str
    text: str
    transliteration: str | None = None
    translation: str | None = None
    source: str | None = None
    note: str | None = None


class SharedOut(ApiModel):
    """То, что видит получатель ссылки — без входа."""

    kind: ShareKind
    title: str
    author: str
    created_at: int
    dua: SharedDua | None = None
    sequence: SharedSequence | None = None
    zikr: SharedZikr | None = None


class ImportOut(ApiModel):
    kind: ShareKind
    # id дуа, поминания или зикра в аккаунте получателя.
    item_id: str
    # Для поминания — id зикров в аккаунте получателя (созданных или найденных такими же).
    zikr_ids: list[str] = Field(default_factory=list)
    cursor: int


# ---------- Статистика ----------


class WeekTotals(ApiModel):
    zikr_count: int
    sessions: int
    completed_sessions: int
    memorize_repetitions: int
    ring_taps: int
    active_days: int


class DayStats(ApiModel):
    date: str
    zikr_count: int
    memorize_repetitions: int
    ring_taps: int
    sessions: int


class TaskStats(ApiModel):
    """По заданиям: поминание или отдельный зикр, запущенный сам по себе."""

    sequence_id: str | None
    title: str
    sessions: int
    completed: int
    count: int
    days: list[int]


class ZikrStats(ApiModel):
    zikr_id: str | None
    title: str
    count: int
    # Сколько раз пункт с этим зикром доведён до цели.
    completed: int
    days: list[int]


class AyahStats(ApiModel):
    surah: int
    ayah: int
    repetitions: int


class MemorizeStats(ApiModel):
    memorize_id: str | None
    title: str
    reference: str | None
    repetitions: int
    sessions: int
    completed: int
    days: list[int]
    ayahs: list[AyahStats]


class WeeklyStats(ApiModel):
    week_start: str
    week_end: str
    tz: str
    totals: WeekTotals
    previous: WeekTotals
    days: list[DayStats]
    tasks: list[TaskStats]
    zikrs: list[ZikrStats]
    memorize: list[MemorizeStats]

    @model_validator(mode="after")
    def _seven(self):
        assert len(self.days) == 7
        return self
