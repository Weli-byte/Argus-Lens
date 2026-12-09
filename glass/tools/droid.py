"""Emülatör/telefon arayüzünü komutla sürmek için yardımcı (uiautomator + adb input). Yalnızca test içindir.

    py -3.14 glass/tools/droid.py texts                  # ekrandaki metinler
    py -3.14 glass/tools/droid.py tap "Komutu çalıştır"  # metne dokun (gerekirse aşağı kaydırarak arar)
    py -3.14 glass/tools/droid.py type "Süt almayı not al" --field "ör. Hocaya"
    py -3.14 glass/tools/droid.py shot ekran.png
    py -3.14 glass/tools/droid.py scroll down|up
Cihaz: GLASS_ADB_SERIAL (varsayılan emulator-5554).
"""
from __future__ import annotations

import os
import re
import subprocess
import sys
import time

ADB = os.environ.get("GLASS_ADB", r"C:\Users\weli1\Android\Sdk\platform-tools\adb.exe")
SERIAL = os.environ.get("GLASS_ADB_SERIAL", "emulator-5554")


def adb(*args: str, binary: bool = False):
    out = subprocess.run([ADB, "-s", SERIAL, *args], capture_output=True)
    return out.stdout if binary else out.stdout.decode("utf-8", "replace")


def nodes() -> list[tuple[str, tuple[int, int, int, int]]]:
    adb("shell", "uiautomator", "dump", "/sdcard/ui.xml")
    xml = adb("shell", "cat", "/sdcard/ui.xml")
    res = []
    for m in re.finditer(r'<node [^>]*?text="([^"]*)"[^>]*?content-desc="([^"]*)"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', xml):
        label = m.group(1) or m.group(2)
        if label:
            res.append((label.replace("&#10;", "\n").replace("&quot;", '"').replace("&apos;", "'").replace("&amp;", "&"),
                        tuple(int(x) for x in m.groups()[2:])))
    return res


def scroll(direction: str = "down") -> None:
    if direction == "down":
        adb("shell", "input", "swipe", "540", "1900", "540", "700", "350")
    else:
        adb("shell", "input", "swipe", "540", "700", "540", "1900", "350")
    time.sleep(0.6)


def find(text: str, tries: int = 8, exact: bool = False):
    for _ in range(tries):
        for label, (x1, y1, x2, y2) in nodes():
            if (label == text) if exact else (text in label):
                if y2 > 300 and y1 < 2300:
                    return (x1 + x2) // 2, (y1 + y2) // 2
        scroll("down")
    return None


def tap(text: str, exact: bool = False) -> bool:
    p = find(text, exact=exact)
    if not p:
        print(f"bulunamadı: {text}")
        return False
    adb("shell", "input", "tap", str(p[0]), str(p[1]))
    time.sleep(0.8)
    return True


def type_text(text: str, field: str) -> bool:
    if not tap(field):
        return False
    # adb input text Türkçe karakter desteklemez: panoya koymak yerine ASCII dışını unicode olarak gönderen yol yok,
    # bu yüzden yalnızca ASCII komutlar ya da ADBKeyboard kullanılmalıdır.
    safe = text.replace(" ", "%s")
    adb("shell", "input", "text", safe)
    adb("shell", "input", "keyevent", "111")  # klavyeyi kapat (ESC)
    time.sleep(0.5)
    return True


def shot(path: str) -> None:
    open(path, "wb").write(adb("exec-out", "screencap", "-p", binary=True))


def main() -> None:
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    cmd, *rest = sys.argv[1:]
    if cmd == "texts":
        for label, b in nodes():
            print(b, label)
    elif cmd == "tap":
        sys.exit(0 if tap(rest[0], exact="--exact" in rest) else 1)
    elif cmd == "type":
        field = rest[rest.index("--field") + 1]
        sys.exit(0 if type_text(rest[0], field) else 1)
    elif cmd == "shot":
        shot(rest[0])
    elif cmd == "scroll":
        scroll(rest[0] if rest else "down")


if __name__ == "__main__":
    main()
