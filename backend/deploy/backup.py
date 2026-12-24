"""Копия базы SQLite без остановки сервера; хранится 14 последних."""

import sqlite3
from datetime import datetime
from pathlib import Path

DB = Path("/var/lib/tasbih-api/tasbih.db")
DIR = Path("/var/backups/tasbih-api")
KEEP = 14

DIR.mkdir(parents=True, exist_ok=True)
target = DIR / f"tasbih-{datetime.now():%Y%m%d-%H%M}.db"
with sqlite3.connect(DB) as src, sqlite3.connect(target) as dst:
    src.backup(dst)
for old in sorted(DIR.glob("tasbih-*.db"))[:-KEEP]:
    old.unlink()
print(f"копия: {target}")
