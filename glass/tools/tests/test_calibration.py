import sys
from pathlib import Path

import pytest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from calibration import coco_name, ece, iou, match  # noqa: E402


def test_iou_ayni_kutu_1_ayrik_0():
    assert iou([0, 0, 10, 10], [0, 0, 10, 10]) == pytest.approx(1.0)
    assert iou([0, 0, 10, 10], [20, 20, 5, 5]) == 0.0
    assert iou([0, 0, 10, 10], [5, 0, 10, 10]) == pytest.approx(50 / 150)


def test_etiket_eslemesi():
    assert coco_name("person") == "person"
    assert coco_name("man") == "person"
    assert coco_name("wine glass") == "wine glass"
    assert coco_name("lamp") is None  # COCO'da yok: değerlendirme dışı


def test_eslesme_aciklayici():
    gts = [("cup", [0, 0, 10, 10]), ("cup", [50, 50, 10, 10])]
    dets = [("cup", [0, 0, 10, 10], 0.9), ("cup", [1, 1, 10, 10], 0.8), ("dog", [50, 50, 10, 10], 0.7)]
    # yüksek güvenli önce eşleşir; aynı gerçek kutu ikinci kez sayılmaz; sınıf farklıysa yanlış
    assert match(dets, gts) == [(0.9, True), (0.8, False), (0.7, False)]


def test_ece():
    # mükemmel kalibrasyon: güven 0.75, doğruluk 0.75
    pairs = [(0.75, True)] * 3 + [(0.75, False)]
    assert ece(pairs, bins=10) == pytest.approx(0.0)
    assert ece([(0.9, False)] * 2, bins=10) == pytest.approx(0.9)
