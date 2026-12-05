"""Draws the Trespass effect's picture into src/main/resources/assets/hivecraft/textures/mob_effect.

An open doorway, in the potion's purple: 18 x 18, the size the game shows an effect at. Run it again
after changing it: python tools/trespass_icon.py
"""

from pathlib import Path

from PIL import Image

OUT = Path(__file__).resolve().parent.parent / "src/main/resources/assets/hivecraft/textures/mob_effect"
FRAME, FRAME_DARK = (58, 44, 76, 255), (34, 26, 46, 255)
GLOW = [(196, 140, 255, 255), (138, 63, 209, 255), (92, 38, 150, 255)]  # the way through: bright in the middle


def icon() -> Image.Image:
    picture = Image.new("RGBA", (18, 18))
    for x in range(4, 14):
        for y in range(2, 16):
            arch = y == 2 and x in (4, 13)  # the top corners are cut off
            if arch:
                continue
            inside = 6 <= x <= 11 and y >= 4
            if inside:
                picture.putpixel((x, y), GLOW[min(abs(2 * x - 17) // 2, 2)])
            else:
                picture.putpixel((x, y), FRAME_DARK if x in (4, 13) or y == 2 else FRAME)
    for x in range(3, 15):  # the step
        picture.putpixel((x, 16), FRAME_DARK)
    return picture


if __name__ == "__main__":
    OUT.mkdir(parents=True, exist_ok=True)
    icon().save(OUT / "trespass.png")
    print(f"wrote {OUT / 'trespass.png'}")
