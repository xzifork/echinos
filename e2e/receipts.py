#!/usr/bin/env python3
"""receipts.py OUT: draws the made-up receipts the end-to-end tests add, as photos with the time they were taken."""
import sys
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

WIDTH, LINE = 1080, 60


def draw(path, taken, rows):
    font = ImageFont.load_default(size=40)
    page = Image.new("RGB", (WIDTH, LINE * (len(rows) + 4)), "white")
    pen = ImageDraw.Draw(page)
    for i, (left, right) in enumerate(rows):
        y = LINE * (i + 2)
        if right is None:
            pen.text((WIDTH / 2, y), left, "black", font, anchor="ma")
        else:
            pen.text((120, y), left, "black", font)
            pen.text((WIDTH - 120, y), right, "black", font, anchor="ra")
    exif = Image.Exif()
    exif.get_ifd(0x8769)[0x9003] = taken  # DateTimeOriginal
    page.save(path, quality=90, exif=exif)


def receipt(shop, date, items, tax):
    subtotal = sum(cents for _, cents in items)
    price = lambda cents: f"{cents / 100:,.2f}"
    return [
        (shop, None), ("12 EXAMPLE STREET", None), ("SPRINGFIELD, IL 62701", None), ("", None),
        ("DATE", date), ("", None),
        *((name, price(cents)) for name, cents in items), ("", None),
        ("SUBTOTAL", price(subtotal)), ("TAX", price(tax)), ("TOTAL", f"${price(subtotal + tax)}"), ("", None),
        ("THANK YOU", None),
    ]


out = Path(sys.argv[1])
out.mkdir(parents=True, exist_ok=True)
draw(out / "hardware.jpg", "2026:11:28 14:32:00",
     receipt("CITY HARDWARE", "11/28/2026", [("HAMMER", 1899), ("WOOD SCREWS", 749), ("PAINT BRUSH", 1299)], 338))
draw(out / "bakery.jpg", "2026:10:03 09:15:00",
     receipt("CORNER BAKERY", "10/03/2026", [("RYE BREAD", 540), ("COFFEE", 320)], 69))
# 20 times as tall as it is wide.
draw(out / "long.jpg", "2026:09:12 18:05:00",
     receipt("VALLEY MARKET", "09/12/2026", [(f"GROCERY ITEM {n}", 100 + n) for n in range(1, 341)], 2500))
