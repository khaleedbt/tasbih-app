import gzip

from tests.conftest import register


async def test_upload_list_and_read(client):
    h = await register(client)
    text = "2026-12-23 06:14:10.946  APP INFO Начато занятие\n2026-12-23 06:14:11.000  BLE RX Q19\n"
    r = await client.post(
        "/diag/logs?device=samsung%20SM-S928B&appVersion=0.3.0&fromMs=1&toMs=2",
        content=gzip.compress(text.encode()), headers={**h, "Content-Type": "application/gzip"},
    )
    assert r.status_code == 201, r.text
    body = r.json()
    assert body["lines"] == 2 and body["device"] == "samsung SM-S928B" and body["appVersion"] == "0.3.0"
    assert body["fromMs"] == 1 and body["toMs"] == 2

    logs = (await client.get("/diag/logs", headers=h)).json()
    assert [l["id"] for l in logs] == [body["id"]]
    r = await client.get(f"/diag/logs/{body['id']}", headers=h)
    assert r.status_code == 200 and r.text == text


async def test_other_user_cannot_read(client):
    a = await register(client, "ali")
    b = await register(client, "omar")
    r = await client.post("/diag/logs", content=gzip.compress(b"x\n"), headers=a)
    log_id = r.json()["id"]
    assert (await client.get(f"/diag/logs/{log_id}", headers=b)).status_code == 404
    assert (await client.get("/diag/logs", headers=b)).json() == []


async def test_rejects_plain_text_and_needs_login(client):
    h = await register(client)
    assert (await client.post("/diag/logs", content=b"not gzip", headers=h)).status_code == 400
    assert (await client.post("/diag/logs", content=gzip.compress(b"x"))).status_code == 401


async def test_rejects_gzip_bomb(client, monkeypatch):
    from app.api import diag

    monkeypatch.setattr(diag, "MAX_TEXT", 1000)
    h = await register(client)
    r = await client.post("/diag/logs", content=gzip.compress(b"a" * 5000), headers=h)
    assert r.status_code == 413
