#!/usr/bin/env python3
"""editor.py OUT: fails unless in every screenshot in OUT named "editor-…", taken right after "Edit", the editor stands directly
above the keyboard and the receipt starts below the status bar.

Maestro cannot compare positions, so they are read from the light theme's colours.
"""
import sys
from pathlib import Path

import numpy
from PIL import Image

# 2.625 pixels per dp.
STATUS_BAR = 63
# 8 dp of space, or 64 dp with a row of suggestions, and a little more for rounding.
BELOW_FIELD = 175


def problem(screenshot):
    screen = numpy.asarray(Image.open(screenshot).convert("RGB")).astype(int)
    height, width, _ = screen.shape
    # The left edge is the desk beside the receipt, and at the field the surface of the editor.
    edge = screen[:, 0]
    # The outline of the field, in the accent colour, is the only thing that wide.
    outlines = numpy.flatnonzero((abs(screen - (0x0B, 0x6B, 0x70)).max(axis=2) < 12).mean(axis=1) > 0.8)
    if not outlines.size:
        return "no field"
    field = outlines[-1]
    others = numpy.flatnonzero(abs(edge[field:] - edge[field]).max(axis=1) > 5)
    if not others.size or field + others[0] > height * 0.8:
        return "no keyboard"
    if others[0] > BELOW_FIELD:
        return f"{others[0]} pixels between the field and the keyboard"
    top = screen[:STATUS_BAR, width * 2 // 5 : width * 3 // 5]
    if abs(top - edge[0]).max() > 5:
        return "the receipt is under the status bar"
    return None


screenshots = sorted(Path(sys.argv[1]).rglob("takeScreenshot/editor-*.png"))
problems = [f"{screenshot}: {found}" for screenshot in screenshots if (found := problem(screenshot))]
if problems or not screenshots:
    sys.exit("\n".join([f"Checked {len(screenshots)} screenshots of the editor.", *problems]))
