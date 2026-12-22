#!/usr/bin/env bash
# Argus Glass demo: aktarım sunucusunu ve gözlük simülasyonunu başlatır.
#   ./run_demo.sh            -> http://localhost:8765 adresini tarayıcıda açın
#   GLASS_RELAY_PORT=9000 ./run_demo.sh
set -euo pipefail
cd "$(dirname "$0")/relay"
PORT="${GLASS_RELAY_PORT:-8765}"
if [ ! -d .venv ]; then
  python3 -m venv .venv
  .venv/bin/pip install -q -r requirements.txt
fi
PY=.venv/bin/python
[ -x "$PY" ] || PY=.venv/Scripts/python
echo "Gözlük simülasyonu: http://localhost:${PORT}  ·  3D simülatör: http://localhost:${PORT}/sim3d.html"
echo "Telefon (ya da tools/fake_phone.py) için aktarım adresi: ws://<bu bilgisayarın IP'si>:${PORT}"
exec "$PY" -m uvicorn relay:app --host 0.0.0.0 --port "$PORT"
