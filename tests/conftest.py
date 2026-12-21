import pytest
from httpx import ASGITransport, AsyncClient
from sqlalchemy.ext.asyncio import async_sessionmaker

from app.config import settings
from app.database import Base, get_db, make_engine
from app.main import app


@pytest.fixture
async def client(tmp_path):
    engine = make_engine(f"sqlite+aiosqlite:///{tmp_path / 'test.db'}")
    async with engine.begin() as conn:
        await conn.run_sync(Base.metadata.create_all)
    sessions = async_sessionmaker(engine, expire_on_commit=False)

    async def _db():
        async with sessions() as s:
            yield s

    app.dependency_overrides[get_db] = _db
    async with AsyncClient(transport=ASGITransport(app=app), base_url="http://test") as c:
        yield c
    app.dependency_overrides.clear()
    await engine.dispose()


async def register(client: AsyncClient, username: str = "ali", password: str = "secret-pass") -> dict:
    r = await client.post("/auth/register", json={"username": username, "password": password})
    assert r.status_code == 201, r.text
    return {"Authorization": f"Bearer {r.json()['accessToken']}"}


@pytest.fixture
def small_pages(monkeypatch):
    monkeypatch.setattr(settings, "sync_page_size", 2)


@pytest.fixture(autouse=True)
def _reset_rate_limit():
    from app.ratelimit import share_lookup

    share_lookup.hits.clear()
    yield
    share_lookup.hits.clear()
