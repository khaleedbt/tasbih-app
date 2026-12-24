"""Тексты ошибок на языке клиента (заголовок Accept-Language): ru — основной, en, ar.

В коде ошибки пишутся по-русски, как раньше; русский текст — ключ перевода.
Шаблон с {n} подходит и для текста с числом («Не больше 2000 записей за запрос»).
В ответе остаются прежние поля, а в `code` — русский ключ, чтобы клиент мог узнать ошибку на любом языке.
"""

import re

from fastapi import FastAPI, Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse
from starlette.exceptions import HTTPException as StarletteHTTPException

LANGS = ("ru", "en", "ar")
DEFAULT = "ru"

T: dict[str, dict[str, str]] = {
    "Нужен вход": {"en": "Sign-in required", "ar": "يلزم تسجيل الدخول"},
    "Имя не может начинаться с guest-": {"en": "The name can't start with guest-", "ar": "لا يمكن أن يبدأ الاسم بـ guest-"},
    "Имя уже занято": {"en": "This name is already taken", "ar": "هذا الاسم مستخدم بالفعل"},
    "У аккаунта уже есть имя и пароль": {"en": "The account already has a name and password", "ar": "للحساب اسم وكلمة مرور بالفعل"},
    "Неверное имя или пароль": {"en": "Wrong name or password", "ar": "الاسم أو كلمة المرور غير صحيحة"},
    "Неверный пароль": {"en": "Wrong password", "ar": "كلمة المرور غير صحيحة"},
    "Настройки ещё не сохранены": {"en": "Settings haven't been saved yet", "ar": "لم تُحفظ الإعدادات بعد"},
    "Журнал слишком большой": {"en": "The log is too large", "ar": "السجل كبير جدًا"},
    "Журнал должен быть сжат gzip": {"en": "The log must be gzip-compressed", "ar": "يجب ضغط السجل بصيغة gzip"},
    "Нет такой записи": {"en": "No such record", "ar": "لا يوجد سجل كهذا"},
    "Код не найден": {"en": "Code not found", "ar": "لم يُعثر على الرمز"},
    "Ссылка не найдена": {"en": "Link not found", "ar": "لم يُعثر على الرابط"},
    "Неизвестный часовой пояс": {"en": "Unknown time zone", "ar": "منطقة زمنية غير معروفة"},
    "Слишком много попыток, подождите минуту": {"en": "Too many attempts, wait a minute", "ar": "محاولات كثيرة جدًا، انتظر دقيقة"},
    "Не больше {n} записей за запрос": {"en": "No more than {n} records per request", "ar": "لا أكثر من {n} سجل في الطلب الواحد"},
    "3–32 символа: латиница, цифры, _ . -": {"en": "3–32 characters: Latin letters, digits, _ . -", "ar": "من 3 إلى 32 خانة: حروف لاتينية وأرقام و _ . -"},
    "Пароль длиннее 72 байт": {"en": "The password is longer than 72 bytes", "ar": "كلمة المرور أطول من 72 بايت"},
    "Пароль — от 8 символов": {"en": "The password must be at least 8 characters", "ar": "يجب ألا تقل كلمة المرور عن 8 خانات"},
    "Неверное значение поля «{field}»": {"en": "Invalid value of the field “{field}”", "ar": "قيمة غير صحيحة للحقل «{field}»"},
    "Ошибка сервера": {"en": "Server error", "ar": "خطأ في الخادم"},
}

# Шаблоны с подстановками → регулярные выражения.
_PATTERNS = [
    (re.compile("^" + re.sub(r"\\\{(\w+)\\\}", r"(?P<\1>.+?)", re.escape(k)) + "$"), k)
    for k in T
    if "{" in k
]


def pick_language(header: str | None) -> str:
    """Первый поддерживаемый язык из Accept-Language с учётом q; иначе русский."""
    if not header:
        return DEFAULT
    weighted = []
    for i, part in enumerate(header.split(",")):
        tag, _, params = part.strip().partition(";")
        q = 1.0
        if params.strip().startswith("q="):
            try:
                q = float(params.strip()[2:])
            except ValueError:
                q = 0.0
        weighted.append((-q, i, tag.strip().lower().split("-")[0]))
    for _, _, lang in sorted(weighted):
        if lang in LANGS:
            return lang
    return DEFAULT


def translate(text: str, lang: str) -> str:
    if lang == DEFAULT:
        return text
    if text in T:
        return T[text].get(lang, text)
    for rx, key in _PATTERNS:
        if m := rx.match(text):
            return T[key].get(lang, key).format(**m.groupdict())
    return text


def message(key: str, lang: str, **params: object) -> str:
    """Текст по ключу-шаблону на нужном языке."""
    return (T[key].get(lang, key) if lang != DEFAULT else key).format(**params)


def _validation_msg(err: dict, lang: str) -> str:
    field = str(err.get("loc", ["?"])[-1])
    if err.get("type") == "value_error":
        # Свои проверки: «Value error, <текст>».
        text = str(err.get("msg", "")).removeprefix("Value error, ")
        return translate(text, lang)
    if field in ("password", "newPassword") and err.get("type") == "string_too_short":
        return message("Пароль — от 8 символов", lang)
    return message("Неверное значение поля «{field}»", lang, field=field)


def install(app: FastAPI) -> None:
    @app.exception_handler(StarletteHTTPException)
    async def _http(request: Request, exc: StarletteHTTPException) -> JSONResponse:
        lang = pick_language(request.headers.get("accept-language"))
        body: dict[str, object] = {"detail": exc.detail}
        if isinstance(exc.detail, str):
            body = {"detail": translate(exc.detail, lang), "code": exc.detail}
        return JSONResponse(body, status_code=exc.status_code, headers=getattr(exc, "headers", None))

    @app.exception_handler(RequestValidationError)
    async def _validation(request: Request, exc: RequestValidationError) -> JSONResponse:
        lang = pick_language(request.headers.get("accept-language"))
        errors = [
            {"loc": list(e.get("loc", [])), "type": e.get("type"), "msg": _validation_msg(e, lang)}
            for e in exc.errors()
        ]
        return JSONResponse({"detail": errors}, status_code=422)
