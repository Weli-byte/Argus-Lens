import sys
from datetime import datetime, timezone
from pathlib import Path
from zoneinfo import ZoneInfo

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from fake_sensors import daytime_tz  # noqa: E402


def test_her_utc_saatinde_yerel_saat_gunduz():
    for h in range(24):
        tz = daytime_tz(h)
        local = datetime(2026, 12, 23, h, 30, tzinfo=timezone.utc).astimezone(ZoneInfo(tz))
        assert 9 <= local.hour <= 20, (h, tz, local.hour)
