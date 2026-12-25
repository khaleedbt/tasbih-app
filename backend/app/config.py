import logging
from pathlib import Path

from pydantic_settings import BaseSettings, SettingsConfigDict

BASE_DIR = Path(__file__).resolve().parent.parent

DEV_SECRET = "dev-secret-change-me-dev-secret-change-me"


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_file=".env", env_file_encoding="utf-8", env_prefix="TASBIH_")

    database_url: str = f"sqlite+aiosqlite:///{BASE_DIR / 'tasbih.db'}"

    # Ключ подписи токенов. В .env обязательно свой: с ключом по умолчанию токен может подделать любой.
    secret_key: str = DEV_SECRET
    access_token_days: int = 30

    # Адрес сервера снаружи — из него строятся ссылки «Поделиться».
    public_url: str = "http://localhost:8000"

    # Сколько записей одной коллекции отдавать за один проход синхронизации.
    sync_page_size: int = 500
    # Сколько записей принимать за один запрос синхронизации (все коллекции вместе).
    sync_max_push: int = 2000

    # Папка со сборками приложения: latest.json и tasbih-<versionCode>.apk. Пишет scripts/publish-release.sh.
    releases_dir: Path = Path("/srv/tasbih-releases")


settings = Settings()

if settings.secret_key == DEV_SECRET:
    logging.getLogger("tasbih").warning("TASBIH_SECRET_KEY не задан: используется ключ для разработки")
