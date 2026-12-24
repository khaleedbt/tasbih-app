"""Недельная статистика: по дням, по заданиям (поминаниям), по зикрам и по заучиванию.

Занятие относится к дню своего начала (started_at) в часовом поясе пользователя:
поминутного журнала нажатий на сервере нет, есть только итог каждого пункта.
"""

from collections import defaultdict
from dataclasses import dataclass, field
from datetime import date, datetime, time, timedelta
from zoneinfo import ZoneInfo

from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.models import MemorizeItem, RingDay, Session, User
from app.schemas import (
    AyahStats,
    DayStats,
    MemorizeStats,
    TaskStats,
    WeeklyStats,
    WeekTotals,
    ZikrStats,
)


def week_start_of(day: date) -> date:
    return day - timedelta(days=day.weekday())


def _bounds(start: date, tz: ZoneInfo) -> tuple[int, int]:
    begin = datetime.combine(start, time.min, tz)
    end = datetime.combine(start + timedelta(days=7), time.min, tz)
    return int(begin.timestamp() * 1000), int(end.timestamp() * 1000)


def reference(m: MemorizeItem | None) -> str | None:
    if m is None or m.surah is None:
        return None
    if m.ayah_from is None:
        return str(m.surah)
    if m.ayah_to is None or m.ayah_to == m.ayah_from:
        return f"{m.surah}:{m.ayah_from}"
    return f"{m.surah}:{m.ayah_from}–{m.ayah_to}"


@dataclass
class _Group:
    title: str
    sessions: int = 0
    completed: int = 0
    count: int = 0
    days: list[int] = field(default_factory=lambda: [0] * 7)
    ayahs: dict[tuple[int, int], int] = field(default_factory=lambda: defaultdict(int))


async def weekly(db: AsyncSession, user: User, start: date, tz: ZoneInfo) -> WeeklyStats:
    prev_start = start - timedelta(days=7)
    lo, _ = _bounds(prev_start, tz)
    begin, end = _bounds(start, tz)

    all_sessions = list(
        await db.scalars(
            select(Session).where(
                Session.user_id == user.id,
                Session.deleted_at.is_(None),
                Session.started_at >= lo,
                Session.started_at < end,
            )
        )
    )
    days = [start + timedelta(days=i) for i in range(7)]
    prev_days = [prev_start + timedelta(days=i) for i in range(7)]
    ring_rows = list(
        await db.scalars(
            select(RingDay).where(
                RingDay.user_id == user.id,
                RingDay.deleted_at.is_(None),
                RingDay.id >= prev_days[0].isoformat(),
                RingDay.id <= days[-1].isoformat(),
            )
        )
    )

    def day_index(ms: int) -> int:
        return (datetime.fromtimestamp(ms / 1000, tz).date() - start).days

    week = [s for s in all_sessions if s.started_at >= begin]
    prev = [s for s in all_sessions if s.started_at < begin]
    week_keys = {d.isoformat() for d in days}
    ring_week = [r for r in ring_rows if r.id in week_keys]
    ring_prev = [r for r in ring_rows if r.id not in week_keys]

    # По дням.
    day_stats = [
        DayStats(date=d.isoformat(), zikr_count=0, memorize_repetitions=0, ring_taps=0, sessions=0) for d in days
    ]
    for r in ring_week:
        day_stats[(date.fromisoformat(r.id) - start).days].ring_taps += r.taps

    tasks: dict[str, _Group] = {}
    zikrs: dict[str, _Group] = {}
    memo: dict[str, _Group] = {}
    memo_ids: set[str] = set()

    for s in week:
        di = day_index(s.started_at)
        if not 0 <= di < 7:
            continue
        ds = day_stats[di]
        ds.sessions += 1
        counted = sum(i.get("counted", 0) for i in s.items)
        done = s.status == "COMPLETED"

        if s.kind == "MEMORIZE":
            ds.memorize_repetitions += counted
            key = s.sequence_id or f"title:{s.title}"
            if s.sequence_id:
                memo_ids.add(s.sequence_id)
            g = memo.setdefault(key, _Group(s.title))
            g.sessions += 1
            g.completed += done
            g.count += counted
            g.days[di] += counted
            for i in s.items:
                if i.get("surah") and i.get("ayah"):
                    g.ayahs[(i["surah"], i["ayah"])] += i.get("counted", 0)
                else:
                    # Отрывок целиком — без номера аята в пункте; разложим ниже по диапазону записи.
                    g.ayahs[(0, 0)] += i.get("counted", 0)
            continue

        ds.zikr_count += counted
        key = s.sequence_id or f"title:{s.title}"
        g = tasks.setdefault(key, _Group(s.title))
        g.title = s.title
        g.sessions += 1
        g.completed += done
        g.count += counted
        g.days[di] += counted
        for i in s.items:
            zkey = i.get("zikr_id") or f"title:{i.get('title')}"
            z = zikrs.setdefault(zkey, _Group(i.get("title", "")))
            z.count += i.get("counted", 0)
            z.completed += 1 if i.get("completed_at") is not None else 0
            z.days[di] += i.get("counted", 0)

    records: dict[str, MemorizeItem] = {}
    if memo_ids:
        rows = await db.scalars(
            select(MemorizeItem).where(MemorizeItem.user_id == user.id, MemorizeItem.id.in_(memo_ids))
        )
        records = {m.id: m for m in rows}

    memorize_out: list[MemorizeStats] = []
    for key, g in memo.items():
        rec = records.get(key)
        whole = g.ayahs.pop((0, 0), 0)
        if whole and rec and rec.surah and rec.ayah_from:
            for a in range(rec.ayah_from, (rec.ayah_to or rec.ayah_from) + 1):
                g.ayahs[(rec.surah, a)] += whole
        memorize_out.append(
            MemorizeStats(
                memorize_id=None if key.startswith("title:") else key,
                title=rec.label if rec else g.title,
                reference=reference(rec),
                repetitions=g.count,
                sessions=g.sessions,
                completed=g.completed,
                days=g.days,
                ayahs=[AyahStats(surah=s, ayah=a, repetitions=n) for (s, a), n in sorted(g.ayahs.items())],
            )
        )

    def totals(sessions: list[Session], ring: list[RingDay], first: date) -> WeekTotals:
        active = {
            (datetime.fromtimestamp(s.started_at / 1000, tz).date() - first).days
            for s in sessions
            if sum(i.get("counted", 0) for i in s.items) > 0
        }
        active |= {(date.fromisoformat(r.id) - first).days for r in ring if r.taps > 0}
        return WeekTotals(
            zikr_count=sum(i.get("counted", 0) for s in sessions if s.kind == "ZIKR" for i in s.items),
            sessions=len(sessions),
            completed_sessions=sum(1 for s in sessions if s.status == "COMPLETED"),
            memorize_repetitions=sum(i.get("counted", 0) for s in sessions if s.kind == "MEMORIZE" for i in s.items),
            ring_taps=sum(r.taps for r in ring),
            active_days=len({d for d in active if 0 <= d < 7}),
        )

    by_count = lambda item: (-item.count, item.title)  # noqa: E731
    return WeeklyStats(
        week_start=days[0].isoformat(),
        week_end=days[-1].isoformat(),
        tz=tz.key,
        totals=totals(week, ring_week, start),
        previous=totals(prev, ring_prev, prev_start),
        days=day_stats,
        tasks=[
            TaskStats(
                sequence_id=None if k.startswith("title:") else k,
                title=g.title,
                sessions=g.sessions,
                completed=g.completed,
                count=g.count,
                days=g.days,
            )
            for k, g in sorted(tasks.items(), key=lambda kv: by_count(kv[1]))
        ],
        zikrs=[
            ZikrStats(
                zikr_id=None if k.startswith("title:") else k,
                title=g.title,
                count=g.count,
                completed=g.completed,
                days=g.days,
            )
            for k, g in sorted(zikrs.items(), key=lambda kv: by_count(kv[1]))
        ],
        memorize=sorted(memorize_out, key=lambda m: (-m.repetitions, m.title)),
    )
