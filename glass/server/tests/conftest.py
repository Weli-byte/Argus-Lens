import sys
from pathlib import Path

# Depo kökü: `glass.server` ve `ai.*` içe aktarımları için
sys.path.insert(0, str(Path(__file__).resolve().parents[3]))
