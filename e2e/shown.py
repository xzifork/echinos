#!/usr/bin/env python3
"""shown.py SCREENSHOT…: fails unless every screenshot of an open receipt shows print on white paper, and each another part."""
import sys

from PIL import Image

seen = set()
for path in sys.argv[1:]:
    screen = Image.open(path).convert("L")
    width, height = screen.size
    page = screen.crop((width // 10, height // 5, width * 9 // 10, height * 3 // 5))
    counts = page.histogram()
    ink, paper = (sum(part) / sum(counts) for part in (counts[:64], counts[250:]))
    print(f"{path}: {ink:.1%} ink, {paper:.1%} paper")
    if ink < 0.005 or paper < 0.5:
        sys.exit("No receipt is shown")
    if page.tobytes() in seen:
        sys.exit("The same part of the receipt is shown again")
    seen.add(page.tobytes())
if not seen:
    sys.exit("There is no screenshot")
