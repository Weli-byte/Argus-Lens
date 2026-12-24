import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from demo_core import audit_line_tr, command_for  # noqa: E402


def test_toplanti_tusu_durumu_tersine_cevirir():
    assert command_for("t", {"meeting": False}) == {"sensors": {"meeting": True}}
    assert command_for("t", {"meeting": True}) == {"sensors": {"meeting": False}}


def test_hiz_tuslari():
    assert command_for("1", {})["sensors"] == {"speed": 0, "inVehicle": False}
    assert command_for("2", {})["sensors"] == {"speed": 8, "inVehicle": False}
    assert command_for("3", {})["sensors"] == {"speed": 15, "inVehicle": True}
    assert command_for("4", {})["sensors"] == {"speed": 45, "inVehicle": True}


def test_bildirim_ve_onay_tuslari():
    assert command_for("b", {})["notify"]["importance"] == "NORMAL"
    assert command_for("B", {})["notify"]["importance"] == "HIGH"
    assert command_for("k", {})["notify"]["importance"] == "CRITICAL"
    assert command_for("m", {}) == {"consent": "mail"}


def test_bilinmeyen_tus_yok_sayilir():
    assert command_for("x", {}) is None


def test_gunluk_satiri_turkce():
    line = audit_line_tr('{"executed":"mail_taslagi","detail":"mail istemcisinde taslak açıldı"}')
    assert "mail_taslagi" in line and "taslak" in line
    au = audit_line_tr('{"audit":{"tsMs":1,"kind":"CONSENT","summary":"Mail taslağı","decision":"APPROVED","how":"PINCH"}}')
    assert "onay" in au.lower() and "APPROVED" in au
    assert "ms" in audit_line_tr('{"lens":{"ms":812,"n":4}}')
    assert audit_line_tr('{"glasses":{"type":"hello"}}') is None
    assert audit_line_tr("bozuk satır") is None
    assert "bekleniyor" in audit_line_tr('{"waiting":"gözlük bekleniyor"}')
