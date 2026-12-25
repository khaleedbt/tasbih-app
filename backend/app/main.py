from fastapi import FastAPI

from app import i18n
from app.api import auth, data, diag, updates

app = FastAPI(
    title="Tasbih API",
    version="0.1.0",
    description="Аккаунт, синхронизация зикров, дуа, поминаний, заучивания, истории и настроек кольца; "
    "«Поделиться» и недельная статистика. Время — миллисекунды UTC, поля — camelCase.",
)
i18n.install(app)
app.include_router(auth.router)
app.include_router(data.router)
app.include_router(diag.router)
app.include_router(updates.router)


@app.get("/health", tags=["Служебное"])
async def health() -> dict[str, str]:
    return {"status": "ok"}
