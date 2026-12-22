"""Geist's digits differ in width; for columns of amounts it has a second set,
all as wide as each other, behind the feature "tnum". Those have no character
of their own, so Android leaves them out of the text of a PDF it writes: every
amount of a report would be there to look at, but not to search or to copy.

This makes the even digits the font's plain ones. (The others are then behind
its feature "pnum": `style` in ui/theme/Theme.kt asks for them.) It changes the
files in place, and nothing when it was done before. After taking in new fonts:

    pip install fonttools
    python3 tools/even-digits.py app/src/main/res/font/geist_*.ttf
"""

import sys

from fontTools.ttLib import TTFont

NOTE = "; digits of one width by default"


def even(font: TTFont) -> dict[str, str]:
    """Which digit of one width stands for which plain one."""
    pairs = {}
    table = font["GSUB"].table
    for feature in table.FeatureList.FeatureRecord:
        if feature.FeatureTag == "tnum":
            for index in feature.Feature.LookupListIndex:
                for part in table.LookupList.Lookup[index].SubTable:
                    pairs.update(getattr(part, "ExtSubTable", part).mapping)
    return pairs


for path in sys.argv[1:]:
    # Its dates and order stay, so that the same font always gives the same file.
    font = TTFont(path, recalcTimestamp=False)
    pairs = even(font)
    for table in font["cmap"].tables:
        for digit in map(ord, "0123456789"):
            table.cmap[digit] = pairs.get(table.cmap[digit], table.cmap[digit])
    widths = {font["hmtx"][font.getBestCmap()[ord(digit)]][0] for digit in "0123456789"}
    if len(widths) != 1:
        sys.exit(f"{path}: the digits still differ in width: {sorted(widths)}")
    for name in font["name"].names:
        if name.nameID == 5 and NOTE not in str(name):
            name.string = str(name) + NOTE
    font.save(path)
    print(f"{path}: digits of {widths.pop()} units")
