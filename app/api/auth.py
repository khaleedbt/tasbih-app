import secrets

from fastapi import APIRouter, HTTPException, status
from sqlalchemy import delete, select

from app.models import SYNCED_MODELS, DiagLog, RingSettings, Share, User
from app.schemas import Credentials, GuestTokenOut, LoginIn, PasswordChange, PasswordConfirm, TokenOut, UserOut
from app.security import CurrentUser, Db, create_token, hash_password, verify_password

router = APIRouter(prefix="/auth", tags=["Аккаунт"])


def token_out(user: User) -> TokenOut:
    token, expires_at = create_token(user)
    return TokenOut(access_token=token, expires_at=expires_at, user=UserOut.model_validate(user))


@router.post("/register", status_code=status.HTTP_201_CREATED, summary="Регистрация")
async def register(body: Credentials, db: Db) -> TokenOut:
    if body.username.startswith("guest-"):
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "Имя не может начинаться с guest-")
    if await db.scalar(select(User.id).where(User.username == body.username)):
        raise HTTPException(status.HTTP_409_CONFLICT, "Имя уже занято")
    user = User(username=body.username, password_hash=hash_password(body.password), token_version=0, change_seq=0)
    db.add(user)
    await db.commit()
    return token_out(user)


@router.post("/guest", status_code=status.HTTP_201_CREATED, summary="Вход без регистрации")
async def guest(db: Db) -> GuestTokenOut:
    """Новый аккаунт без имени и пароля. Телефон хранит `username` и `secret` и входит ими через /auth/login."""
    secret = secrets.token_urlsafe(32)
    while True:
        username = f"guest-{secrets.token_hex(5)}"
        if not await db.scalar(select(User.id).where(User.username == username)):
            break
    user = User(username=username, password_hash=hash_password(secret), token_version=0, change_seq=0, is_guest=True)
    db.add(user)
    await db.commit()
    return GuestTokenOut(**token_out(user).model_dump(), secret=secret)


@router.post("/claim", summary="Задать имя и пароль гостевому аккаунту — данные остаются")
async def claim(body: Credentials, user: CurrentUser, db: Db) -> TokenOut:
    if not user.is_guest:
        raise HTTPException(status.HTTP_409_CONFLICT, "У аккаунта уже есть имя и пароль")
    if body.username.startswith("guest-"):
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, "Имя не может начинаться с guest-")
    if await db.scalar(select(User.id).where(User.username == body.username)):
        raise HTTPException(status.HTTP_409_CONFLICT, "Имя уже занято")
    user.username = body.username
    user.password_hash = hash_password(body.password)
    user.is_guest = False
    # Секрет телефона больше не действует, токены — тоже.
    user.token_version += 1
    await db.commit()
    return token_out(user)


@router.post("/login", summary="Вход")
async def login(body: LoginIn, db: Db) -> TokenOut:
    user = await db.scalar(select(User).where(User.username == body.username))
    if not verify_password(body.password, user.password_hash if user else None):
        raise HTTPException(status.HTTP_401_UNAUTHORIZED, "Неверное имя или пароль")
    return token_out(user)


@router.get("/me", summary="Текущий пользователь")
async def me(user: CurrentUser) -> UserOut:
    return UserOut.model_validate(user)


@router.post("/password", summary="Сменить пароль; прежние токены перестают действовать")
async def change_password(body: PasswordChange, user: CurrentUser, db: Db) -> TokenOut:
    if not verify_password(body.current_password, user.password_hash):
        raise HTTPException(status.HTTP_403_FORBIDDEN, "Неверный пароль")
    user.password_hash = hash_password(body.new_password)
    user.token_version += 1
    await db.commit()
    return token_out(user)


@router.post("/logout-all", summary="Выйти на всех устройствах")
async def logout_all(user: CurrentUser, db: Db) -> TokenOut:
    user.token_version += 1
    await db.commit()
    return token_out(user)


@router.post("/delete", status_code=status.HTTP_204_NO_CONTENT, summary="Удалить аккаунт и все данные")
async def delete_account(body: PasswordConfirm, user: CurrentUser, db: Db) -> None:
    if not verify_password(body.password, user.password_hash):
        raise HTTPException(status.HTTP_403_FORBIDDEN, "Неверный пароль")
    for model in [*SYNCED_MODELS, RingSettings, Share, DiagLog]:
        await db.execute(delete(model).where(model.user_id == user.id))
    await db.delete(user)
    await db.commit()
