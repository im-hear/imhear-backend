"""Local-only BE fixtures using DATA processing. No provider/network market API calls.

Run with DATA's venv and PYTHONPATH=../DATA/src. Only replay-kiwoom-be16 and
replay-api-integration fixtures are written; live datasets are never modified.
"""

import os
from datetime import UTC, datetime, timedelta

# Fixed local Compose endpoints, independent of any live shell configuration.
os.environ.update(MYSQL_HOST="127.0.0.1", MYSQL_PORT="13306", MYSQL_USER="market_data",
                  MYSQL_PASSWORD="local-development-only", MYSQL_DATABASE="market_data",
                  REDIS_URL="redis://127.0.0.1:16379/0")

from imhear_market_data.processing import initialize, process_tick
from imhear_market_data.quote_cache import cache_client, cache_key, put_quote
from imhear_market_data.storage import connect
from imhear_market_data.ticks import Tick


def main():
    db, cache = connect(), cache_client()
    try:
        initialize(db)
        for dataset, date in (("replay-kiwoom-be16", datetime(2026, 12, 7, tzinfo=UTC)),
                              ("replay-api-integration", datetime(2026, 12, 3, tzinfo=UTC))):
            for symbol in ("005930", "000660"):
                ticks = [Tick(dataset=dataset, symbol=symbol, event_time=date+timedelta(seconds=sec),
                              received_at=date+timedelta(seconds=121), price=price,
                              volume=volume, cumulative_volume=cumulative)
                         for sec, price, volume, cumulative in ((0,"90",1,1),(120,"120",2,3))]
                for tick in ticks:
                    process_tick(db,tick)
                # Intentionally lagging Redis for Kiwoom, existing KIS check remains current.
                cache.delete(cache_key(dataset,symbol))
                if symbol == "005930":
                    put_quote(cache,ticks[0] if "kiwoom" in dataset else ticks[-1])
        with db.cursor() as cur:
            cur.execute("EXPLAIN SELECT payload FROM processing_latest WHERE dataset=%s AND symbol=%s",
                        ("replay-kiwoom-be16","005930"))
            row=cur.fetchone()
            print({key:row[key] for key in ("type","key","rows")})
        print("Ready: isolated replay quotes/bars; Kiwoom Redis=90, DB=120.")
    finally:
        cache.close()
        db.close()


if __name__ == "__main__":
    main()
