#!/usr/bin/env python3
"""Models for the legs and lattice arches that hold Riverkeeper decks up over water.

Each support cell is one of: a leg (four piles down to the bed), lattice (piles with cross bracing, where the arch
passes below the cell), or a cell the arch rib crosses. A rib cell is described by the height of the rib's top line
at its two ends, in pixels from the cell's floor, so neighbouring cells line up exactly. The chord table here must
match DeckSpan.chords() in Java, which picks a cell's shape by its index.

    python3 art/deck_support_assets.py
"""
from __future__ import annotations

import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import riverkeeper_building_assets as rk  # noqa: E402

RIB = 3
STEP, LOWEST, HIGHEST = 4, -16, 32
PILES = ((1, 3), (13, 15))


def chords():
    """Mirror of DeckSpan.chords(): every rib line a cell can hold, in table order."""
    return [(a, b) for a in range(LOWEST, HIGHEST + 1, STEP) for b in range(LOWEST, HIGHEST + 1, STEP)
            if abs(a - b) <= 16 and max(a, b) > 0 and min(a, b) - RIB < 16]


def piles(bottom=None):
    """Four piles under the deck's own, from {x: floor} (default 0) to the top of the cell."""
    parts = []
    for x0, x1 in PILES:
        for z0, z1 in PILES:
            low = 0 if bottom is None else bottom(x0, x1)
            if low < 16:
                parts.append(rk.box(f"pile_{x0}_{z0}", [x0, max(0, low), z0], [x1, 16, z1], "wet"))
    return parts


def leg():
    parts = piles()
    # A lashed tie between each pair of piles along the walkway, as on the deck above.
    for z0, z1 in PILES:
        parts.append(rk.box(f"tie_{z0}", [3, 7, z0 + .5], [13, 8.5, z1 - .5], "wood"))
        for x0, x1 in PILES:
            parts.insert(0, rk.box(f"lashing_{x0}_{z0}", [x0, 7, z0], [x1, 8.5, z1], "rope"))
    return rk.shell(parts)


def diagonal(name, z0, z1, angle):
    """A brace across the cell between the piles, as a 45° plank in the walkway's plane."""
    length = 10 * 2 ** .5
    piece = rk.box(name, [8 - length / 2, 7.25, z0 + .25], [8 + length / 2, 8.75, z1 - .25], "wood")
    piece["rotation"] = {"origin": [8, 8, (z0 + z1) / 2], "axis": "z", "angle": angle, "rescale": False}
    return piece


def web():
    parts = rk.shell(piles())
    for z0, z1 in PILES:
        parts += [diagonal(f"brace_{z0}_a", z0, z1, 45), diagonal(f"brace_{z0}_b", z0, z1, -45)]
    return parts


def rib_top(a, b, x):
    return a + (b - a) * x / 16


def arch(a, b):
    """The rib's top runs from height a at x=0 to b at x=16; piles stand on it and lattice fills above."""
    parts = []
    for x in range(0, 16, 2):
        top = rib_top(a, b, x + 1)
        low, high = max(0, top - RIB), min(16, top)
        if high - low > 1e-6:
            for z0, z1 in PILES:
                parts.append(rk.box(f"rib_{x}_{z0}", [x, low, z0], [x + 2, high, z1], "wet"))
            # Cross ties hold the two ribs together every half block.
            if x % 8 == 6:
                parts.append(rk.box(f"rib_tie_{x}", [x, low, 3], [x + 2, high, 13], "wood"))
    parts += piles(lambda x0, x1: max(rib_top(a, b, x0), rib_top(a, b, x1)))
    # Where the cell is tall enough above the rib, brace it like lattice.
    if min(a, b) <= 2:
        for z0, z1 in PILES:
            parts.append(rk.box(f"spandrel_tie_{z0}", [3, 13, z0 + .5], [13, 14.5, z1 - .5], "wood"))
    return rk.shell(parts)


def name(a, b):
    def part(n):
        return ("m" if n < 0 else "") + str(abs(n))
    return f"riverkeeper_deck_arch_{part(a)}_{part(b)}"


def main():
    rk.export("riverkeeper_deck_leg", leg(), "wet")
    rk.export("riverkeeper_deck_web", web(), "wet")
    table = chords()
    variants = {}
    for axis, turn in (("x", 0), ("z", 90)):
        variants[f"axis={axis},shape=0"] = {"model": "riversandroots:block/riverkeeper_deck_leg", "y": turn}
        variants[f"axis={axis},shape=1"] = {"model": "riversandroots:block/riverkeeper_deck_web", "y": turn}
    for index, (a, b) in enumerate(table, start=2):
        rk.export(name(a, b), arch(a, b), "wet")
        for axis, turn in (("x", 0), ("z", 90)):
            variants[f"axis={axis},shape={index}"] = {"model": "riversandroots:block/" + name(a, b), "y": turn}
    rk.write(rk.ASSETS / "blockstates/riverkeeper_deck_support.json", {"variants": variants})
    print(f"Generated deck legs, lattice and {len(table)} arch rib cells.")


if __name__ == "__main__":
    main()
