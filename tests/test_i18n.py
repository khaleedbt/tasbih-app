from app.i18n import pick_language, translate
from tests.conftest import register


def test_pick_language():
    assert pick_language(None) == "ru"
    assert pick_language("en-US") == "en"
    assert pick_language("ar") == "ar"
    assert pick_language("de-DE") == "ru"
    assert pick_language("de;q=1, ar;q=0.5, en;q=0.8") == "en"


def test_translate_template():
    assert translate("Не больше 2000 записей за запрос", "en") == "No more than 2000 records per request"
    assert translate("Что-то новое", "ar") == "Что-то новое"


async def test_http_error_languages(client):
    await register(client, "ali")
    body = {"username": "ali", "password": "secret-pass"}
    r = await client.post("/auth/register", json=body)
    assert r.json() == {"detail": "Имя уже занято", "code": "Имя уже занято"}
    r = await client.post("/auth/register", json=body, headers={"Accept-Language": "en-GB,en;q=0.9"})
    assert r.json()["detail"] == "This name is already taken"
    r = await client.get("/auth/me", headers={"Accept-Language": "ar"})
    assert r.status_code == 401 and r.json()["detail"] == "يلزم تسجيل الدخول"
    assert r.headers["www-authenticate"] == "Bearer"
    r = await client.get("/shares/AAAAAAA", headers={"Accept-Language": "en"})
    assert r.status_code == 404 and r.json()["code"] == "Код не найден"


async def test_validation_languages(client):
    r = await client.post("/auth/register", json={"username": "a", "password": "secret-pass"}, headers={"Accept-Language": "en"})
    assert r.status_code == 422
    assert r.json()["detail"][0]["msg"] == "3–32 characters: Latin letters, digits, _ . -"
    r = await client.post("/auth/register", json={"username": "bob", "password": "short"})
    assert r.json()["detail"][0]["msg"] == "Пароль — от 8 символов"
    r = await client.post("/auth/register", json={"username": "bob"}, headers={"Accept-Language": "ar"})
    assert r.json()["detail"][0]["msg"] == "قيمة غير صحيحة للحقل «password»"
