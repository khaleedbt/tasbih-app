from fastapi import FastAPI

from app.api import auth, data

app = FastAPI(
    title="Tasbih API",
    version="0.1.0",
    description="Аккаунт, синхронизация зикров, дуа, поминаний, заучивания, истории и настроек кольца; "
    "«Поделиться» и недельная статистика. Время — миллисекунды UTC, поля — camelCase.",
)
app.include_router(auth.router)
app.include_router(data.router)


@app.get("/health", tags=["Служебное"])
async def health() -> dict[str, str]:
    return {"status": "ok"}
