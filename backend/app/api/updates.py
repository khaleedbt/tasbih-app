"""Обновление приложения: телефон спрашивает последнюю версию и скачивает сборку.

Файлы кладёт `scripts/publish-release.sh` в `settings.releases_dir`:
`latest.json` (versionCode, versionName, file, sha256, size, notes) и сами `tasbih-<versionCode>.apk`.
Без входа: сборка та же, что у всех.
"""

import json
import re

from fastapi import APIRouter, HTTPException, status
from fastapi.responses import FileResponse

from app.config import settings
from app.schemas import ApiModel

router = APIRouter(prefix="/app", tags=["Обновление"])

APK_NAME = re.compile(r"^tasbih-\d{1,9}\.apk$")


class ReleaseOut(ApiModel):
    version_code: int
    version_name: str
    url: str
    sha256: str
    size: int
    notes: str = ""


@router.get("/latest", summary="Последняя версия приложения")
async def latest() -> ReleaseOut:
    try:
        raw = json.loads((settings.releases_dir / "latest.json").read_text("utf-8"))
        name = str(raw["file"])
        if not APK_NAME.match(name):
            raise ValueError(name)
        return ReleaseOut(
            version_code=int(raw["versionCode"]),
            version_name=str(raw["versionName"]),
            url=f"/app/apk/{name}",
            sha256=str(raw["sha256"]).lower(),
            size=int(raw["size"]),
            notes=str(raw.get("notes", ""))[:1000],
        )
    except (OSError, ValueError, KeyError, TypeError):
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Сборки пока нет") from None


@router.get("/apk/{name}", summary="Скачать сборку", response_class=FileResponse)
async def apk(name: str) -> FileResponse:
    path = settings.releases_dir / name
    if not APK_NAME.match(name) or not path.is_file():
        raise HTTPException(status.HTTP_404_NOT_FOUND, "Нет такой сборки")
    return FileResponse(path, media_type="application/vnd.android.package-archive", filename=name)
