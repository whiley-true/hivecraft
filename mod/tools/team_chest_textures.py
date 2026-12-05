"""Draws the team chest's textures into src/main/resources/assets/hivecraft/textures/block.

The chest is one dark stone model for every team. The trim pictures are white and grey on nothing:
the game tints them with the team's colour (gold on the item). Run it again after changing it:
python tools/team_chest_textures.py
"""

import random
from pathlib import Path

from PIL import Image

OUT = Path(__file__).resolve().parent.parent / "src/main/resources/assets/hivecraft/textures/block"
STONE = [(34, 37, 46), (40, 44, 54), (46, 50, 62), (52, 57, 70)]
EDGE = (22, 24, 30)
SEAM_TOP, SEAM_BOTTOM = 6, 8  # the trim band, in rows of the 16 x 16 picture: where the lid meets the body


def stone(seed: int) -> Image.Image:
    dice = random.Random(seed)
    picture = Image.new("RGBA", (16, 16))
    for x in range(16):
        for y in range(16):
            picture.putpixel((x, y), dice.choices(STONE, weights=[2, 5, 4, 1])[0] + (255,))
    return picture


def side() -> Image.Image:
    picture = stone(1)
    for x in range(16):
        picture.putpixel((x, SEAM_TOP - 1), EDGE + (255,))
        picture.putpixel((x, SEAM_BOTTOM + 1), EDGE + (255,))
        picture.putpixel((x, 15), EDGE + (255,))
        picture.putpixel((x, 2), STONE[3] + (255,))
    for y in range(2, 16):  # the picture is shown from x 1 to 15 and y 2 to 16
        picture.putpixel((1, y), EDGE + (255,))
        picture.putpixel((14, y), EDGE + (255,))
    return picture


def side_trim() -> Image.Image:
    picture = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    for x in range(16):
        picture.putpixel((x, SEAM_TOP), (255, 255, 255, 255))
        picture.putpixel((x, SEAM_TOP + 1), (225, 225, 225, 255))
        picture.putpixel((x, SEAM_BOTTOM), (170, 170, 170, 255))
    return picture


def top() -> Image.Image:
    picture = stone(2)
    for i in range(1, 15):
        for at in ((i, 1), (i, 14), (1, i), (14, i)):
            picture.putpixel(at, EDGE + (255,))
    for i in range(4, 12):  # the sunk panel the team's mark sits in
        for at in ((i, 4), (i, 11), (4, i), (11, i)):
            picture.putpixel(at, EDGE + (255,))
    return picture


def top_trim() -> Image.Image:
    picture = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    for x in range(6, 10):
        for y in range(6, 10):
            picture.putpixel((x, y), (255, 255, 255, 255) if x < 9 and y < 9 else (190, 190, 190, 255))
    return picture


def latch() -> Image.Image:
    picture = Image.new("RGBA", (16, 16), (255, 255, 255, 255))
    for y in range(16):
        picture.putpixel((1, y), (200, 200, 200, 255))
    picture.putpixel((0, 3), (150, 150, 150, 255))
    picture.putpixel((1, 3), (150, 150, 150, 255))
    return picture


if __name__ == "__main__":
    OUT.mkdir(parents=True, exist_ok=True)
    for name, picture in {"side": side(), "side_trim": side_trim(), "top": top(), "top_trim": top_trim(),
                          "bottom": stone(3), "latch": latch()}.items():
        picture.save(OUT / f"team_chest_{name}.png")
        print("wrote", OUT / f"team_chest_{name}.png")
