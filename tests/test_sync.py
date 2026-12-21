from tests.conftest import register


def zikr(id: str, updated: int, title: str = "Субханаллах", deleted: int | None = None) -> dict:
    return {
        "id": id,
        "createdAt": 1,
        "updatedAt": updated,
        "deletedAt": deleted,
        "title": title,
        "text": "سبحان الله",
        "defaultTarget": 33,
    }


async def sync(client, h, since=None, **changes):
    r = await client.post("/sync", headers=h, json={"since": since, "changes": changes})
    assert r.status_code == 200, r.text
    return r.json()


async def test_push_then_pull_on_other_device(client):
    h = await register(client)
    first = await sync(client, h, zikrs=[zikr("z1", 10)], sequences=[
        {"id": "s1", "createdAt": 1, "updatedAt": 10, "name": "Утро", "items": [{"zikrId": "z1", "target": 100}]}
    ])
    # Своё только что отправленное не возвращается.
    assert first["changes"]["zikrs"] == [] and first["rejected"] == []

    other = await sync(client, h)
    assert [z["id"] for z in other["changes"]["zikrs"]] == ["z1"]
    assert other["changes"]["sequences"][0]["items"] == [{"zikrId": "z1", "target": 100}]
    assert other["cursor"] == first["cursor"]

    # Ничего нового — пусто.
    again = await sync(client, h, since=other["cursor"])
    assert again["changes"]["zikrs"] == [] and again["cursor"] == other["cursor"]


async def test_newer_wins_tie_goes_to_server(client):
    h = await register(client)
    await sync(client, h, zikrs=[zikr("z1", 10, "A")])

    older = await sync(client, h, since=1, zikrs=[zikr("z1", 5, "old")])
    assert older["rejected"] == ["z1"]
    assert older["changes"]["zikrs"][0]["title"] == "A"

    tie = await sync(client, h, zikrs=[zikr("z1", 10, "tie")])
    assert tie["rejected"] == ["z1"]

    newer = await sync(client, h, zikrs=[zikr("z1", 20, "B")])
    assert newer["rejected"] == []
    assert (await client.get("/zikrs", headers=h)).json()[0]["title"] == "B"


async def test_delete_reaches_other_device_but_not_first_sync(client):
    h = await register(client)
    s = await sync(client, h, zikrs=[zikr("z1", 10), zikr("z2", 10)])
    cursor = s["cursor"]
    await sync(client, h, zikrs=[zikr("z1", 20, deleted=20)])

    later = await sync(client, h, since=cursor)
    assert [(z["id"], z["deletedAt"]) for z in later["changes"]["zikrs"]] == [("z1", 20)]

    fresh = await sync(client, h)
    assert [z["id"] for z in fresh["changes"]["zikrs"]] == ["z2"]
    assert [z["id"] for z in (await client.get("/zikrs", headers=h)).json()] == ["z2"]


async def test_paging(client, small_pages):
    h = await register(client)
    await sync(client, h, zikrs=[zikr(f"z{i}", 10) for i in range(5)])
    seen, since, pages = [], None, 0
    while True:
        r = await sync(client, h, since=since)
        seen += [z["id"] for z in r["changes"]["zikrs"]]
        since = r["cursor"]
        pages += 1
        if not r["hasMore"]:
            break
    assert sorted(seen) == [f"z{i}" for i in range(5)] and len(seen) == 5
    assert pages == 3


async def test_users_are_isolated(client):
    a = await register(client, "ali")
    b = await register(client, "bilal")
    await sync(client, a, zikrs=[zikr("same-id", 10, "Ali's")])
    await sync(client, b, zikrs=[zikr("same-id", 5, "Bilal's")])
    assert (await client.get("/zikrs", headers=a)).json()[0]["title"] == "Ali's"
    assert (await client.get("/zikrs", headers=b)).json()[0]["title"] == "Bilal's"


async def test_all_collections_roundtrip(client):
    h = await register(client)
    changes = {
        "duas": [{"id": "d1", "createdAt": 1, "updatedAt": 1, "title": "Перед сном", "text": "بِاسْمِكَ",
                  "translation": "С Твоим именем", "source": "Бухари"}],
        "memorize": [{"id": "m1", "createdAt": 1, "updatedAt": 1, "label": "Аль-Мульк 1–5", "repetitions": 25,
                      "completions": 2, "surah": 67, "ayahFrom": 1, "ayahTo": 5, "perAyah": True}],
        "sessions": [{"id": "x1", "createdAt": 1, "updatedAt": 2, "title": "Утро", "status": "COMPLETED",
                      "startedAt": 1, "finishedAt": 2, "kind": "ZIKR",
                      "items": [{"position": 0, "zikrId": "z1", "title": "С", "target": 33, "counted": 33,
                                 "completedAt": 2}]}],
        "ringDays": [{"id": "2026-12-21", "createdAt": 1, "updatedAt": 1, "taps": 500, "offlineTaps": 120}],
    }
    await sync(client, h, **changes)
    got = (await sync(client, h))["changes"]
    for name, items in changes.items():
        assert len(got[name]) == 1, name
        for key, value in items[0].items():
            if key == "items":
                # Сервер дополняет пункты полями по умолчанию.
                assert [{k: it[k] for k in value[0]} for it in got[name][0][key]] == value
            else:
                assert got[name][0][key] == value, (name, key)


async def test_validation(client):
    h = await register(client)
    bad_day = {"id": "21.12.2026", "createdAt": 1, "updatedAt": 1, "taps": 1}
    r = await client.post("/sync", headers=h, json={"changes": {"ringDays": [bad_day]}})
    assert r.status_code == 422
    assert (await client.post("/sync", json={})).status_code == 401


async def test_deletion_by_id(client):
    h = await register(client)
    s = await sync(client, h, zikrs=[zikr("z1", 10), zikr("z2", 10)])
    r = await client.post("/sync", headers=h, json={"since": s["cursor"], "deletions": [
        {"collection": "zikrs", "id": "z1", "deletedAt": 20},
        {"collection": "zikrs", "id": "never-sent", "deletedAt": 20},
        {"collection": "zikrs", "id": "z2", "deletedAt": 5},  # на сервере изменение позже удаления
    ]})
    body = r.json()
    assert body["rejected"] == ["z2"]
    assert [z["id"] for z in body["changes"]["zikrs"]] == ["z2"]
    assert [z["id"] for z in (await client.get("/zikrs", headers=h)).json()] == ["z2"]
    later = await sync(client, h, since=s["cursor"])
    assert [(z["id"], z["deletedAt"]) for z in later["changes"]["zikrs"]] == [("z1", 20)]
