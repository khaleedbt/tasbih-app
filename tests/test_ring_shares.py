from tests.conftest import register
from tests.test_sync import sync, zikr

SETTINGS = {
    "goal": 100,
    "screenOffTime": 10,
    "screenFlipped": False,
    "zikrReminder": {"minutes": 240, "from": "08:00", "to": "22:00"},
    "prayer": {"enabled": True, "method": 3, "hanafiAsr": False},
}


async def test_ring_settings(client):
    h = await register(client)
    assert (await client.get("/ring/settings", headers=h)).status_code == 404

    r = await client.put("/ring/settings", headers=h, json={"settings": SETTINGS, "updatedAt": 10})
    assert r.status_code == 200 and r.json()["accepted"]
    got = (await client.get("/ring/settings", headers=h)).json()
    assert got["settings"]["zikrReminder"] == {"minutes": 240, "from": "08:00", "to": "22:00"}

    stale = await client.put("/ring/settings", headers=h, json={"settings": {"goal": 1}, "updatedAt": 5})
    assert stale.json()["accepted"] is False and stale.json()["settings"]["goal"] == 100


async def test_ring_settings_reject_location(client):
    h = await register(client)
    body = {"settings": {**SETTINGS, "latitude": 1.0, "longitude": 2.0}, "updatedAt": 1}
    assert (await client.put("/ring/settings", headers=h, json=body)).status_code == 422


DUA = {"id": "d1", "createdAt": 1, "updatedAt": 1, "title": "Перед сном", "text": "بِاسْمِكَ اللَّهُمَّ",
       "translation": "С Твоим именем, о Аллах"}


async def test_share_dua(client):
    a = await register(client, "ali")
    b = await register(client, "bilal")
    await sync(client, a, duas=[DUA])

    r = await client.post("/shares", headers=a, json={"kind": "dua", "itemId": "d1"})
    assert r.status_code == 201
    token = r.json()["token"]
    assert r.json()["url"].endswith(f"/shares/{token}")

    public = (await client.get(f"/shares/{token}")).json()
    assert public["author"] == "ali" and public["dua"]["translation"] == DUA["translation"]

    imp = (await client.post(f"/shares/{token}/import", headers=b)).json()
    duas = (await client.get("/duas", headers=b)).json()
    assert [d["id"] for d in duas] == [imp["itemId"]] and duas[0]["title"] == "Перед сном"
    # Получатель видит импорт и через синхронизацию.
    assert [d["id"] for d in (await sync(client, b))["changes"]["duas"]] == [imp["itemId"]]

    assert (await client.get("/shares", headers=a)).json()[0]["imports"] == 1
    assert (await client.delete(f"/shares/{token}", headers=b)).status_code == 404
    assert (await client.delete(f"/shares/{token}", headers=a)).status_code == 204
    assert (await client.get(f"/shares/{token}")).status_code == 404
    assert (await client.post(f"/shares/{token}/import", headers=b)).status_code == 404


async def test_share_sequence_reuses_same_zikrs(client):
    a = await register(client, "ali")
    b = await register(client, "bilal")
    seq = {"id": "s1", "createdAt": 1, "updatedAt": 1, "name": "Утро",
           "items": [{"zikrId": "z1", "target": 100}, {"zikrId": "z2"}]}
    await sync(client, a, zikrs=[zikr("z1", 1, "Субханаллах"), zikr("z2", 1, "Альхамдулиллах")], sequences=[seq])
    # У получателя «Субханаллах» уже есть.
    await sync(client, b, zikrs=[zikr("mine", 1, "Субханаллах")])

    token = (await client.post("/shares", headers=a, json={"kind": "sequence", "itemId": "s1"})).json()["token"]
    public = (await client.get(f"/shares/{token}")).json()
    assert [i["zikr"]["title"] for i in public["sequence"]["items"]] == ["Субханаллах", "Альхамдулиллах"]

    imp = (await client.post(f"/shares/{token}/import", headers=b)).json()
    assert imp["zikrIds"][0] == "mine"
    assert len((await client.get("/zikrs", headers=b)).json()) == 2
    s = (await client.get("/sequences", headers=b)).json()[0]
    assert s["items"] == [{"zikrId": "mine", "target": 100}, {"zikrId": imp["zikrIds"][1], "target": None}]


async def test_cannot_share_others_or_deleted(client):
    a = await register(client, "ali")
    b = await register(client, "bilal")
    await sync(client, a, duas=[DUA])
    assert (await client.post("/shares", headers=b, json={"kind": "dua", "itemId": "d1"})).status_code == 404
    await sync(client, a, duas=[{**DUA, "updatedAt": 2, "deletedAt": 2}])
    assert (await client.post("/shares", headers=a, json={"kind": "dua", "itemId": "d1"})).status_code == 404


async def test_share_zikr_by_code(client):
    import re

    from app.ratelimit import share_lookup

    share_lookup.hits.clear()
    a = await register(client, "ali")
    b = await register(client, "bilal")
    await sync(client, a, zikrs=[zikr("z1", 1, "Субханаллах")])

    r = (await client.post("/shares", headers=a, json={"kind": "zikr", "itemId": "z1"})).json()
    code = r["code"]
    assert re.fullmatch(r"[A-HJKMNP-Z2-9]{7}", code)
    # Повторно — тот же код.
    assert (await client.post("/shares", headers=a, json={"kind": "zikr", "itemId": "z1"})).json()["code"] == code

    # Код вводят строчными и с дефисом.
    typed = code[:3].lower() + "-" + code[3:].lower()
    public = (await client.get(f"/shares/{typed}")).json()
    assert public["kind"] == "zikr" and public["zikr"]["title"] == "Субханаллах"

    imp = (await client.post(f"/shares/{typed}/import", headers=b)).json()
    assert imp["kind"] == "zikr"
    again = (await client.post(f"/shares/{code}/import", headers=b)).json()
    # Такой зикр уже есть — второй раз не добавляется.
    assert again["itemId"] == imp["itemId"]
    assert len((await client.get("/zikrs", headers=b)).json()) == 1


async def test_share_code_updates_content(client):
    from app.ratelimit import share_lookup

    share_lookup.hits.clear()
    a = await register(client, "ali")
    seq = {"id": "s1", "createdAt": 1, "updatedAt": 1, "name": "Утро", "items": [{"zikrId": "z1"}]}
    await sync(client, a, zikrs=[zikr("z1", 1)], sequences=[seq])
    code = (await client.post("/shares", headers=a, json={"kind": "sequence", "itemId": "s1"})).json()["code"]
    await sync(client, a, sequences=[{**seq, "updatedAt": 2, "name": "Утро и вечер"}])
    assert (await client.post("/shares", headers=a, json={"kind": "sequence", "itemId": "s1"})).json()["code"] == code
    assert (await client.get(f"/shares/{code}")).json()["sequence"]["name"] == "Утро и вечер"


async def test_code_guessing_is_limited(client):
    from app.ratelimit import share_lookup

    share_lookup.hits.clear()
    codes = [(await client.get("/shares/AAAAAAA")).status_code for _ in range(35)]
    assert codes[:30] == [404] * 30 and set(codes[30:]) == {429}
    share_lookup.hits.clear()
