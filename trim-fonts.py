#!/usr/bin/env python3
"""Makes the small fonts in assets/fonts from the full variable ones. Needs fonttools.

    ./trim-fonts.py Inter.ttf assets/fonts/inter.ttf opsz=14 wght=400:800
    ./trim-fonts.py SpaceGrotesk.ttf assets/fonts/space.ttf wght=700

Keeps Western and Central European letters and punctuation; Android's own fonts cover everything else.
"""
import io
import sys

from fontTools import subset
from fontTools.ttLib import TTFont
from fontTools.varLib import instancer

source, target, *axes = sys.argv[1:]
keep = [*range(0x20, 0x180), *range(0x2000, 0x2070),
        *range(0x20A0, 0x20C0), 0x2122, *range(0x2190, 0x2194), 0x2212, 0x25BE]
limits = {}
for axis in axes:
    name, value = axis.split("=")
    ends = [float(v) for v in value.split(":")]
    limits[name] = tuple(ends) if len(ends) > 1 else ends[0]

font = TTFont(source)
options = subset.Options()
options.layout_features = ["kern", "liga", "clig", "rlig", "calt", "ccmp", "locl", "mark", "mkmk"]
options.hinting = False  # Android does not use it.
subsetter = subset.Subsetter(options)
subsetter.populate(unicodes=keep)
subsetter.subset(font)
trimmed = io.BytesIO()
font.save(trimmed)
font = TTFont(trimmed)
if limits:  # A font with a fixed weight has no axes.
    font = instancer.instantiateVariableFont(font, limits)
font.save(target)
