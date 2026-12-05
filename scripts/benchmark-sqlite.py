#!/usr/bin/env python3
"""Бенчмарк SQLite на 100 000 памятников и планы трёх запросов.

Запуск: python3 scripts/benchmark-sqlite.py
Результат печатается в stdout и сохраняется в docs/benchmarks-sqlite.txt.
"""
from __future__ import annotations

import pathlib
import sqlite3
import statistics
import subprocess
import tempfile
import time

ROOT = pathlib.Path(__file__).resolve().parents[1]
MIGRATIONS = ROOT / "src/main/resources/db/migration/sqlite"
OUT = ROOT / "docs/benchmarks-sqlite.txt"


def main() -> None:
    with tempfile.TemporaryDirectory(prefix="archaeo-bench-") as tmp:
        db = pathlib.Path(tmp) / "bench.db"
        conn = sqlite3.connect(db)
        conn.execute("PRAGMA journal_mode=WAL")
        conn.execute("PRAGMA foreign_keys=ON")
        for script in sorted(MIGRATIONS.glob("V*.sql")):
            conn.executescript(script.read_text(encoding="utf-8"))
        conn.commit()

        started = time.perf_counter()
        conn.execute("BEGIN")
        conn.execute(
            """
            WITH RECURSIVE cnt(x) AS (
              SELECT 1 UNION ALL SELECT x + 1 FROM cnt WHERE x < 100000
            )
            INSERT INTO monument
              (name, site_type, epoch_id, district, latitude, longitude,
               description, protection_status, published, sync_uuid, row_version)
            SELECT 'Бенчмарк памятник ' || x,
                   CASE x % 4 WHEN 0 THEN 'Городище' WHEN 1 THEN 'Поселение'
                              WHEN 2 THEN 'Могильник' ELSE 'Археологический памятник' END,
                   1 + (x % 5),
                   CASE x % 5 WHEN 0 THEN 'Бавария' WHEN 1 THEN 'Бранденбург'
                              WHEN 2 THEN 'Тюрингия' WHEN 3 THEN 'Саксония' ELSE 'Гессен' END,
                   48.0 + (x % 1000) / 1000.0,
                   8.0 + (x % 1000) / 1000.0,
                   'Синтетическая запись бенчмарка',
                   'Учебная запись', 1,
                   printf('00000000-0000-4000-8000-%012d', x), 1
            FROM cnt
            """
        )
        conn.commit()
        insert_seconds = time.perf_counter() - started
        conn.execute("ANALYZE")
        conn.commit()

        queries = {
            "fts_search": """
                SELECT count(*) FROM monument m
                JOIN monument_fts f ON f.rowid = m.monument_id
                WHERE monument_fts MATCH 'бенчмарк*' AND m.deleted_at IS NULL
            """,
            "filtered_page": """
                SELECT m.monument_id, m.name, m.site_type, m.district
                FROM monument m
                WHERE m.deleted_at IS NULL AND m.site_type = 'Городище'
                  AND m.district = 'Бранденбург'
                ORDER BY m.name LIMIT 50
            """,
            "join_page": """
                SELECT m.monument_id, m.name, e.name
                FROM monument m JOIN epoch e ON e.epoch_id = m.epoch_id
                WHERE m.deleted_at IS NULL
                ORDER BY m.name LIMIT 50
            """,
        }
        lines = [
            "SQLite benchmark",
            f"rows=100000 insert_seconds={insert_seconds:.3f}",
            f"file_mb={db.stat().st_size / 1_048_576:.1f}",
            "",
        ]
        for name, sql in queries.items():
            plan = [" ".join(str(x) for x in row) for row in conn.execute("EXPLAIN QUERY PLAN " + sql)]
            timings = []
            for _ in range(30):
                start = time.perf_counter()
                list(conn.execute(sql))
                timings.append((time.perf_counter() - start) * 1000)
            lines.append(f"[{name}] avg_ms={statistics.mean(timings):.3f} "
                         f"p95_ms={sorted(timings)[int(len(timings) * 0.95) - 1]:.3f}")
            lines.extend("  " + row for row in plan)
            lines.append("")
        conn.close()
        text = "\n".join(lines)
        print(text)
        OUT.write_text(text + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
