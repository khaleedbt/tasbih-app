"""Простое ограничение частоты по адресу клиента — против подбора кодов «Поделиться».

Хранится в памяти процесса: сервер работает одним процессом. Адрес берётся из заголовков nginx (--proxy-headers).
"""

import time
from collections import defaultdict, deque

from fastapi import HTTPException, Request, status


class RateLimit:
    def __init__(self, limit: int, window_s: float):
        self.limit = limit
        self.window = window_s
        self.hits: dict[str, deque[float]] = defaultdict(deque)

    def __call__(self, request: Request) -> None:
        now = time.monotonic()
        if len(self.hits) > 10_000:
            # Забыть давно молчащие адреса, чтобы память не росла.
            for ip in [ip for ip, q in self.hits.items() if not q or q[-1] < now - self.window]:
                del self.hits[ip]
        q = self.hits[request.client.host if request.client else "?"]
        while q and q[0] < now - self.window:
            q.popleft()
        if len(q) >= self.limit:
            raise HTTPException(status.HTTP_429_TOO_MANY_REQUESTS, "Слишком много попыток, подождите минуту")
        q.append(now)


# Открыть или добавить по коду: 30 раз в минуту с одного адреса.
share_lookup = RateLimit(limit=30, window_s=60)
