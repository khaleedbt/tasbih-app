from datetime import UTC, datetime

from tests.conftest import register
from tests.test_sync import sync


def ms(*args) -> int:
    return int(datetime(*args, tzinfo=UTC).timestamp() * 1000)


def session(id, started, title, items, kind="ZIKR", seq=None, status="COMPLETED"):
    return {"id": id, "createdAt": started, "updatedAt": started, "startedAt": started, "title": title,
            "status": status, "kind": kind, "sequenceId": seq,
            "items": [{"position": n, **it} for n, it in enumerate(items)]}


def item(title, counted, target=33, zikr=None, done=True, surah=None, ayah=None):
    return {"title": title, "zikrId": zikr, "counted": counted, "target": target,
            "completedAt": 1 if done else None, "surah": surah, "ayah": ayah}


async def test_weekly(client):
    h = await register(client)
    sessions = [
        # Понедельник 14.12, 10:00 UTC.
        session("a", ms(2026, 12, 14, 10), "Утро", [item("С", 33, zikr="z1"), item("А", 33, zikr="z2")], seq="s1"),
        # 14.12 22:30 UTC — в Дамаске (UTC+3) это уже вторник 01:30.
        session("b", ms(2026, 12, 14, 22, 30), "Утро", [item("С", 10, zikr="z1", done=False)], seq="s1",
                status="STOPPED"),
        # Отдельный зикр без поминания.
        session("c", ms(2026, 12, 16, 8), "Салават", [item("Салават", 100, 100, zikr="z3")]),
        # Заучивание по аятам и отрывком целиком.
        session("m1", ms(2026, 12, 17, 8), "Аль-Мульк 1–2",
                [item("Аль-Мульк, аят 1", 25, 25, surah=67, ayah=1),
                 item("Аль-Мульк, аят 2", 25, 25, surah=67, ayah=2)], kind="MEMORIZE", seq="mem1"),
        session("m2", ms(2026, 12, 18, 8), "Аль-Ихлас", [item("Аль-Ихлас", 10, 10)], kind="MEMORIZE", seq="mem2"),
        # Прошлая неделя.
        session("old", ms(2026, 12, 9, 8), "Утро", [item("С", 50, zikr="z1")], seq="s1"),
        # Удалённое не считается.
        {**session("del", ms(2026, 12, 15, 8), "X", [item("X", 999)]), "deletedAt": 5},
    ]
    memorize = [
        {"id": "mem1", "createdAt": 1, "updatedAt": 1, "label": "Аль-Мульк 1–2", "repetitions": 25,
         "surah": 67, "ayahFrom": 1, "ayahTo": 2, "perAyah": True},
        {"id": "mem2", "createdAt": 1, "updatedAt": 1, "label": "Аль-Ихлас", "repetitions": 10,
         "surah": 112, "ayahFrom": 1, "ayahTo": 4},
    ]
    ring = [{"id": "2026-12-14", "createdAt": 1, "updatedAt": 1, "taps": 300},
            {"id": "2026-12-10", "createdAt": 1, "updatedAt": 1, "taps": 40}]
    await sync(client, h, sessions=sessions, memorize=memorize, ringDays=ring)

    r = await client.get("/stats/weekly", headers=h, params={"tz": "Asia/Damascus", "weekStart": "2026-12-17"})
    assert r.status_code == 200, r.text
    s = r.json()

    assert (s["weekStart"], s["weekEnd"]) == ("2026-12-14", "2026-12-20")
    assert [d["zikrCount"] for d in s["days"]] == [66, 10, 100, 0, 0, 0, 0]
    assert [d["memorizeRepetitions"] for d in s["days"]] == [0, 0, 0, 50, 10, 0, 0]
    assert s["days"][0]["ringTaps"] == 300
    assert s["totals"] == {"zikrCount": 176, "sessions": 5, "completedSessions": 4, "memorizeRepetitions": 60,
                           "ringTaps": 300, "activeDays": 5}
    assert s["previous"]["zikrCount"] == 50 and s["previous"]["ringTaps"] == 40

    assert [(t["title"], t["count"], t["sessions"], t["completed"]) for t in s["tasks"]] == [
        ("Салават", 100, 1, 1), ("Утро", 76, 2, 1)]
    z1 = next(z for z in s["zikrs"] if z["zikrId"] == "z1")
    assert (z1["count"], z1["completed"], z1["days"][:2]) == (43, 1, [33, 10])

    mulk, ikhlas = s["memorize"]
    assert (mulk["reference"], mulk["repetitions"]) == ("67:1–2", 50)
    assert [(a["surah"], a["ayah"], a["repetitions"]) for a in mulk["ayahs"]] == [(67, 1, 25), (67, 2, 25)]
    # Отрывок целиком: повторения засчитаны каждому аяту диапазона.
    assert [(a["ayah"], a["repetitions"]) for a in ikhlas["ayahs"]] == [(1, 10), (2, 10), (3, 10), (4, 10)]


async def test_weekly_bad_tz_and_empty(client):
    h = await register(client)
    assert (await client.get("/stats/weekly", headers=h, params={"tz": "Mars/Base"})).status_code == 422
    s = (await client.get("/stats/weekly", headers=h)).json()
    assert s["totals"]["sessions"] == 0 and len(s["days"]) == 7
