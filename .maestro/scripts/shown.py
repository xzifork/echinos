#!/usr/bin/env python3
"""shown.py PHOTOS OUT: fails unless every screenshot in OUT that is named after a photo in PHOTOS shows that photo.

Maestro's assertScreenshot compares with a screenshot of the same size and position, but a receipt stands higher or lower with
the Android version and the text below it. So a part of the screen is looked for in the photo: the difference is up to 14 (of
255) for the right photo and from 21 for another receipt's.
"""
import sys
from pathlib import Path

import cv2
import numpy
from PIL import Image, ImageOps
from pillow_heif import register_heif_opener

# By the end of the screenshot's name: how large the photo is shown, and from where in the photo on.
VIEWS = {"scrolled": (1, 0.5), "zoomed": (2.5, 0.5), "shared": (0.709, 0)}


def difference(screenshot, photo, zoom, start):
    """Between the middle of the screen and the part of the photo most like it."""
    screen = Image.open(screenshot).convert("RGB")
    photo = ImageOps.exif_transpose(Image.open(photo)).convert("RGB")
    width, height = screen.size
    # As wide as the app shows it at 1x: with a margin of 16 dp at both sides, at 2.625 pixels per dp.
    page = ImageOps.scale(photo, (width - 84) / photo.width)
    page = page.crop((0, int(page.height * start), page.width, page.height))
    part = screen.crop((width * 20 // 100, height * 39 // 100, width * 80 // 100, height * 60 // 100))
    part = ImageOps.scale(part, 1 / zoom)
    found = cv2.matchTemplate(numpy.asarray(page), numpy.asarray(part), cv2.TM_SQDIFF).min()
    return (max(found, 0) / (part.width * part.height * 3)) ** 0.5


register_heif_opener()
photos = {photo.stem: photo for photo in Path(sys.argv[1]).iterdir()}
compared = 0
wrong = []
for screenshot in sorted(Path(sys.argv[2]).rglob("takeScreenshot/*.png")):
    name, _, view = screenshot.stem.partition("-")
    if name in photos:
        result = difference(screenshot, photos[name], *VIEWS.get(view, (1, 0)))
        print(f"{screenshot.stem}: {result:.1f}")
        compared += 1
        if result > 17:
            wrong.append(str(screenshot))
if wrong or not compared:
    sys.exit(f"Compared {compared} screenshots. These do not show their photo: {wrong}")
