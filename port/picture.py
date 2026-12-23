#!/usr/bin/env python3
"""Measures how far a capture is from a picture of the iPhone showing the same page.

    pip install pillow
    picture.py IPHONE.png CAPTURE.png --width 440 --band 16:210 --band 32:200:120-780 [--sheet BOTH.png]

Both pictures show a screen of the same width in points. A band is a range of
columns, with a range of rows if not all count. Everything drawn in it is one
block after the other from top to bottom: a line of text, a bar, the edge of a
card. Blocks are compared in their order, upper and lower end, in points. The
letters of the two fonts differ by up to a point in height, their places do not.
Nothing is written, and the iPhone's picture never goes into this repository.
"""

import argparse

from PIL import Image


class Picture:
    def __init__(self, path, width):
        self.image = Image.open(path).convert("RGB")
        self.scale = self.image.width / width
        self.pixels = self.image.load()

    def blocks(self, left, right, top, bottom, difference):
        """[(upper, lower)] of what is drawn between two columns, in points."""
        columns = range(int(left * self.scale), int(right * self.scale), 2)
        found, start = [], None
        last = min(self.image.height, int(bottom * self.scale))
        for y in range(int(top * self.scale), last):
            row = [self.pixels[x, y] for x in columns]
            ground = max(set(row), key=row.count)
            drawn = any(max(abs(a - b) for a, b in zip(pixel, ground)) > difference for pixel in row)
            if drawn and start is None:
                start = y
            if not drawn and start is not None:
                found.append((start / self.scale, y / self.scale))
                start = None
        return found


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("iphone")
    parser.add_argument("capture")
    parser.add_argument("--width", type=float, required=True)
    parser.add_argument("--band", action="append", required=True)
    parser.add_argument("--difference", type=int, default=40, help="how much brighter or darker than its row a pixel is that counts")
    parser.add_argument("--sheet", help="both beside each other, at the size of the smaller one")
    arguments = parser.parse_args()
    phone, here = Picture(arguments.iphone, arguments.width), Picture(arguments.capture, arguments.width)
    offsets = []
    for band in arguments.band:
        columns, _, rows = band.partition(":")[0:3] if band.count(":") == 0 else (":".join(band.split(":")[:2]), "", ":".join(band.split(":")[2:]))
        left, right = map(float, columns.split(":"))
        top, bottom = map(float, rows.split("-")) if rows else (0, phone.image.height / phone.scale)
        there, mine = (picture.blocks(left, right, top, bottom, arguments.difference) for picture in (phone, here))
        print(f"{columns}: {len(there)} blocks on the iPhone, {len(mine)} here")
        for (a, b), (c, d) in zip(there, mine):
            offsets += [abs(((a + b) - (c + d)) / 2)]
            print(f"  {a:6.1f} {b:6.1f}   {c:6.1f} {d:6.1f}   {((c + d) - (a + b)) / 2:+.1f}")
    if offsets:
        print(f"{len(offsets)} blocks, middle off by {sum(offsets) / len(offsets):.1f} on average and {max(offsets):.1f} at most")
    if arguments.sheet:
        height = min(phone.image.height, here.image.height)
        parts = [p.image.resize((round(p.image.width * height / p.image.height), height), Image.LANCZOS) for p in (phone, here)]
        sheet = Image.new("RGB", (sum(p.width for p in parts) + 40, height), (128, 128, 128))
        sheet.paste(parts[0], (0, 0))
        sheet.paste(parts[1], (parts[0].width + 40, 0))
        sheet.save(arguments.sheet)


if __name__ == "__main__":
    main()
