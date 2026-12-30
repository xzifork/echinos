#!/usr/bin/env python3
"""receipts.py OUT: draws the made-up receipts the end-to-end tests add, one in each format that phones decode in
their own way: a JPEG turned by its EXIF orientation, as cameras store it, HEIC and WebP.

The photo picker of newer Androids names a photo only by its time, so each has its own (yesterday, UTC like the emulator).
"""
import os
import sys
from datetime import datetime, timedelta, timezone
from pathlib import Path

from PIL import ExifTags, Image, ImageDraw, ImageFont
from pillow_heif import register_heif_opener

WIDTH, LINE = 1080, 60


def draw(path, hour, rows, turned=False):
    font = ImageFont.load_default(size=40)
    page = Image.new("RGB", (WIDTH, LINE * (len(rows) + 4)), "white")
    pen = ImageDraw.Draw(page)
    for i, (left, right) in enumerate(rows, start=2):
        if right is None:
            pen.text((WIDTH / 2, LINE * i), left, "black", font, anchor="ma")
        else:
            pen.text((120, LINE * i), left, "black", font)
            pen.text((WIDTH - 120, LINE * i), right, "black", font, anchor="ra")
    exif = Image.Exif()
    if turned:
        page = page.rotate(90, expand=True)
        exif[ExifTags.Base.Orientation] = 6
    page.save(path, quality=90, exif=exif)
    taken = (datetime.now(timezone.utc) - timedelta(days=1)).replace(hour=hour, minute=0, second=0).timestamp()
    os.utime(path, (taken, taken))


def receipt(shop, date, items, tax):
    def price(cents):
        return f"{cents / 100:,.2f}"

    subtotal = sum(cents for _, cents in items)
    return [
        (shop, None), ("12 EXAMPLE STREET", None), ("SPRINGFIELD, IL 62701", None), ("", None),
        ("DATE", date), ("", None),
        *((name, price(cents)) for name, cents in items), ("", None),
        ("SUBTOTAL", price(subtotal)), ("TAX", price(tax)), ("TOTAL", f"${price(subtotal + tax)}"), ("", None),
        ("THANK YOU", None),
    ]


register_heif_opener()
out = Path(sys.argv[1])
out.mkdir(parents=True, exist_ok=True)
draw(out / "hardware.jpg", 14, receipt("CITY HARDWARE", "11/28/2026", [("HAMMER", 1899), ("WOOD SCREWS", 749), ("PAINT BRUSH", 1299)], 338), turned=True)
draw(out / "bakery.heic", 9, receipt("CORNER BAKERY", "10/03/2026", [("RYE BREAD", 540), ("COFFEE", 320)], 69))
draw(out / "florist.webp", 11, receipt("GREEN FLORIST", "10/17/2026", [("TULIPS", 1200), ("VASE", 1650)], 242))
# About 20 times as tall as it is wide.
draw(out / "long.jpg", 18, receipt("VALLEY MARKET", "09/12/2026", [(f"GROCERY ITEM {n}", 100 + n) for n in range(1, 341)], 2500))
