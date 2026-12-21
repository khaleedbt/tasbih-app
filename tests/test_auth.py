from tests.conftest import register


async def test_register_login_me(client):
    h = await register(client, "Ali")
    me = (await client.get("/auth/me", headers=h)).json()
    assert me["username"] == "ali"

    r = await client.post("/auth/login", json={"username": "ALI", "password": "secret-pass"})
    assert r.status_code == 200
    assert r.json()["user"]["username"] == "ali"


async def test_duplicate_and_bad_input(client):
    await register(client, "ali")
    r = await client.post("/auth/register", json={"username": "Ali", "password": "secret-pass"})
    assert r.status_code == 409
    assert (await client.post("/auth/register", json={"username": "a", "password": "secret-pass"})).status_code == 422
    assert (await client.post("/auth/register", json={"username": "bob", "password": "short"})).status_code == 422


async def test_wrong_password_and_unknown_user(client):
    await register(client)
    assert (await client.post("/auth/login", json={"username": "ali", "password": "nope-nope"})).status_code == 401
    assert (await client.post("/auth/login", json={"username": "zed", "password": "nope-nope"})).status_code == 401


async def test_no_or_bad_token(client):
    assert (await client.get("/auth/me")).status_code == 401
    assert (await client.get("/auth/me", headers={"Authorization": "Bearer junk"})).status_code == 401


async def test_password_change_revokes_old_tokens(client):
    old = await register(client)
    r = await client.post(
        "/auth/password", headers=old, json={"currentPassword": "secret-pass", "newPassword": "another-pass"}
    )
    assert r.status_code == 200
    new = {"Authorization": f"Bearer {r.json()['accessToken']}"}
    assert (await client.get("/auth/me", headers=old)).status_code == 401
    assert (await client.get("/auth/me", headers=new)).status_code == 200
    assert (await client.post("/auth/login", json={"username": "ali", "password": "another-pass"})).status_code == 200


async def test_delete_account(client):
    h = await register(client)
    zikr = {"id": "z1", "createdAt": 1, "updatedAt": 1, "title": "Т", "text": "т", "defaultTarget": 33}
    await client.post("/sync", headers=h, json={"changes": {"zikrs": [zikr]}})
    assert (await client.post("/auth/delete", headers=h, json={"password": "bad-password"})).status_code == 403
    assert (await client.post("/auth/delete", headers=h, json={"password": "secret-pass"})).status_code == 204
    assert (await client.get("/auth/me", headers=h)).status_code == 401
    # Имя снова свободно, данных нет.
    h2 = await register(client)
    assert (await client.get("/zikrs", headers=h2)).json() == []
