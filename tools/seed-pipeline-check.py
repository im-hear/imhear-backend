"""Generate isolated replay fixtures with the existing DATA code. Never calls KIS."""

import os
import sys
from datetime import UTC, datetime, timedelta
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "imhear-market-data" / "src"))

from imhear_market_data.processing import initialize, process_tick
from imhear_market_data.quote_cache import cache_client, cache_key, recover_quote
from imhear_market_data.storage import connect
from imhear_market_data.ticks import Tick

os.environ.setdefault("MYSQL_PASSWORD", "local-development-only")
dataset = "replay-api-integration"
db = connect()
cache = cache_client()
try:
    initialize(db)
    for symbol in ("005930", "000660"):
        for seconds, price, volume, cumulative in ((0, "90", 1, 1), (120, "120", 2, 3)):
            tick = Tick(dataset=dataset, symbol=symbol,
                        event_time=datetime(2026, 12, 3, tzinfo=UTC) + timedelta(seconds=seconds),
                        received_at=datetime(2026, 12, 3, 0, 2, 1, tzinfo=UTC),
                        price=price, volume=volume, cumulative_volume=cumulative)
            process_tick(db, tick)
        recover_quote(db, cache, dataset, symbol)
    cache.delete(cache_key(dataset, "000660"))
    print("Replay fixtures ready: 005930 cached, 000660 database fallback. No live data changed.")
finally:
    cache.close()
    db.close()
