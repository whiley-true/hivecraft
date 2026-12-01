"""Draws the spray paint the title screen puts over the game's logo: a line through MINE and HIVE above it.

Everything in the picture is drawn here, from strokes and dots; none of it is Mojang's. The game's own logo
is never copied or changed: HiveTitleScreen draws it from the player's game and then this picture on top.

    python tools/logo_spray.py            writes the texture into src/main/resources
    python tools/logo_spray.py preview.png <screenshot>   also pastes it on a 854x480 screenshot to look at

The picture is 136 x 56 screen units (the size HiveTitleScreen draws it at), stored at twice that. Needs Pillow.
"""

import math
import random
import sys
from pathlib import Path

from PIL import Image, ImageDraw

W, H = 136, 56  # screen units; HiveTitleScreen.SPRAY_WIDTH and SPRAY_HEIGHT
STORE = 2  # texture pixels per unit
DRAW = 8  # drawn at this many pixels per unit, then shrunk, so edges come out soft
OUT = Path(__file__).resolve().parent.parent / "src/main/resources/assets/hivecraft/textures/gui/logo_spray.png"

HONEY = (255, 190, 20)
RED = (205, 35, 30)
SHADOW = (20, 14, 0)

# HIVE as strokes, in units, before it is tilted
LETTERS = [
    ((18, 6), (18, 30)), ((40, 6), (40, 30)), ((18, 18), (40, 18)),  # H
    ((52, 6), (52, 30)),  # I
    ((63, 6), (75, 30)), ((75, 30), (87, 6)),  # V
    ((99, 6), (99, 30)), ((99, 6), (118, 6)), ((99, 18), (114, 18)), ((99, 30), (118, 30)),  # E
]
TILT = math.radians(-4)  # rising to the right
PIVOT = (68, 18)
STRIKE = ((3, 47), (131, 43))  # the line through MINE
DRIPS = [((18, 30), 9), ((75, 30), 12), ((99, 30), 7), ((60, 45.2), 6)]  # where paint runs, and how far


def tilt(point):
    x, y = point[0] - PIVOT[0], point[1] - PIVOT[1]
    return (PIVOT[0] + x * math.cos(TILT) - y * math.sin(TILT), PIVOT[1] + x * math.sin(TILT) + y * math.cos(TILT))


def dot(draw, x, y, radius, colour, alpha):
    box = [(x - radius) * DRAW, (y - radius) * DRAW, (x + radius) * DRAW, (y + radius) * DRAW]
    draw.ellipse(box, fill=colour + (alpha,))


def spray(image, start, end, colour, radius, rng, mist=True):
    """A stroke of the can from start to end: a solid core, a wobble in the hand, and mist around it."""
    layer = Image.new("RGBA", image.size, (0, 0, 0, 0))
    draw = ImageDraw.Draw(layer)
    length = math.dist(start, end)
    steps = max(2, int(length * 6))
    for step in range(steps + 1):
        along = step / steps
        x = start[0] + (end[0] - start[0]) * along + rng.gauss(0, 0.12)
        y = start[1] + (end[1] - start[1]) * along + rng.gauss(0, 0.12)
        dot(draw, x, y, radius * rng.uniform(0.9, 1.08), colour, 255)
        if mist:
            for _ in range(5):
                dot(draw, x + rng.gauss(0, radius * 1.15), y + rng.gauss(0, radius * 1.15), rng.uniform(0.12, 0.3), colour, rng.randint(70, 170))
    image.alpha_composite(layer)


def draw_all(image, colour_of, offset, rng, mist):
    def moved(point):
        return (point[0] + offset, point[1] + offset)

    for start, end in LETTERS:
        spray(image, moved(tilt(start)), moved(tilt(end)), colour_of(HONEY), 2.1, rng, mist)
    spray(image, moved(STRIKE[0]), moved(STRIKE[1]), colour_of(RED), 1.7, rng, mist)
    for (x, y), length in DRIPS:
        top = tilt((x, y)) if y < 40 else (x, y)
        colour = HONEY if y < 40 else RED
        spray(image, moved(top), moved((top[0], top[1] + length)), colour_of(colour), 0.55, rng, False)
        spray(image, moved((top[0], top[1] + length)), moved((top[0], top[1] + length + 0.4)), colour_of(colour), 0.8, rng, False)


def make():
    rng = random.Random(2026)
    image = Image.new("RGBA", (W * DRAW, H * DRAW), (0, 0, 0, 0))
    shadow = Image.new("RGBA", image.size, (0, 0, 0, 0))
    draw_all(shadow, lambda colour: SHADOW, 0.7, random.Random(2026), False)
    shadow.putalpha(shadow.getchannel("A").point(lambda a: a * 150 // 255))
    image.alpha_composite(shadow)
    draw_all(image, lambda colour: colour, 0, rng, True)
    return image.resize((W * STORE, H * STORE), Image.LANCZOS)


if __name__ == "__main__":
    picture = make()
    OUT.parent.mkdir(parents=True, exist_ok=True)
    picture.save(OUT)
    print("wrote", OUT)
    if len(sys.argv) == 3:
        # a 854x480 window at GUI scale 2, with the 8 and 31 pixel window frame the capture has
        shot = Image.open(sys.argv[2]).convert("RGBA")
        logo_x = 427 // 2 - 128
        shot.alpha_composite(picture, (8 + (logo_x - 6) * 2, 31 + 6 * 2))
        shot.save(sys.argv[1])
        print("wrote", sys.argv[1])
