from tests.test_sync import sync, zikr


async def test_guest_login_sync_and_claim(client):
    r = await client.post("/auth/guest")
    assert r.status_code == 201
    g = r.json()
    assert g["user"]["guest"] is True and g["user"]["username"].startswith("guest-")
    h = {"Authorization": f"Bearer {g['accessToken']}"}
    await sync(client, h, zikrs=[zikr("z1", 10)])

    # Токен истёк — телефон входит заново своим секретом.
    again = await client.post("/auth/login", json={"username": g["user"]["username"], "password": g["secret"]})
    assert again.status_code == 200

    # Задать имя и пароль: данные остаются, секрет и старые токены больше не действуют.
    c = await client.post("/auth/claim", headers=h, json={"username": "Ali", "password": "secret-pass"})
    assert c.status_code == 200 and c.json()["user"] == {**c.json()["user"], "username": "ali", "guest": False}
    h2 = {"Authorization": f"Bearer {c.json()['accessToken']}"}
    assert [z["id"] for z in (await client.get("/zikrs", headers=h2)).json()] == ["z1"]
    assert (await client.get("/auth/me", headers=h)).status_code == 401
    old = await client.post("/auth/login", json={"username": g["user"]["username"], "password": g["secret"]})
    assert old.status_code == 401
    assert (await client.post("/auth/claim", headers=h2, json={"username": "bob", "password": "secret-pass"})).status_code == 409


async def test_claim_name_taken_and_reserved(client):
    await client.post("/auth/register", json={"username": "ali", "password": "secret-pass"})
    h = {"Authorization": f"Bearer {(await client.post('/auth/guest')).json()['accessToken']}"}
    assert (await client.post("/auth/claim", headers=h, json={"username": "ali", "password": "secret-pass"})).status_code == 409
    r = await client.post("/auth/claim", headers=h, json={"username": "guest-x", "password": "secret-pass"})
    assert r.status_code == 422
    r = await client.post("/auth/register", json={"username": "guest-abc", "password": "secret-pass"})
    assert r.status_code == 422
