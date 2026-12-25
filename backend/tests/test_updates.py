import hashlib
import json

import pytest

from app.config import settings


@pytest.fixture
def releases(tmp_path, monkeypatch):
    monkeypatch.setattr(settings, "releases_dir", tmp_path)
    return tmp_path


async def test_no_release_yet(client, releases):
    assert (await client.get("/app/latest")).status_code == 404


async def test_latest_and_download(client, releases):
    data = b"PK\x03\x04fake apk"
    (releases / "tasbih-65.apk").write_bytes(data)
    (releases / "latest.json").write_text(json.dumps({
        "versionCode": 65, "versionName": "0.4.65", "file": "tasbih-65.apk",
        "sha256": hashlib.sha256(data).hexdigest(), "size": len(data), "notes": "Найти кольцо",
    }))
    r = await client.get("/app/latest")
    assert r.status_code == 200, r.text
    body = r.json()
    assert body == {
        "versionCode": 65, "versionName": "0.4.65", "url": "/app/apk/tasbih-65.apk",
        "sha256": hashlib.sha256(data).hexdigest(), "size": len(data), "notes": "Найти кольцо",
    }
    r = await client.get(body["url"])
    assert r.status_code == 200 and r.content == data
    assert r.headers["content-type"] == "application/vnd.android.package-archive"


async def test_only_apk_names_served(client, releases):
    (releases / "latest.json").write_text("{}")
    assert (await client.get("/app/apk/latest.json")).status_code == 404
    assert (await client.get("/app/apk/..%2Flatest.json")).status_code == 404
    assert (await client.get("/app/apk/tasbih-1.apk")).status_code == 404
    assert (await client.get("/app/latest")).status_code == 404
