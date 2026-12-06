"""Draws the three camera items into src/main/resources/assets/hivecraft/textures/item: the digital camera,
the selfie stick and the selfie camera (a camera on the stick's end), 16 x 16 each.

Each picture is written out below a letter to a pixel; "." is nothing. Run it again after changing one:
python tools/camera_textures.py
"""

from pathlib import Path

from PIL import Image

OUT = Path(__file__).resolve().parent.parent / "src/main/resources/assets/hivecraft/textures/item"
COLOURS = {"k": "#1c1c22", "g": "#5a5f6b", "l": "#8a909c", "d": "#3a3d46", "b": "#2d6cdf", "w": "#cfe6ff", "r": "#d8443c",
           "y": "#f2c94c", "s": "#b8bcc6", "h": "#2b2b30", "o": "#e07a2f", "c": "#6b7080"}
PICTURES = {
    "digital_camera": [
        "................", "................", "....kkk.........", "...kkrrk..kkk...", ".kkkkkkkkkkyykk.", ".kllllllllllllk.",
        ".klggggkkkggglk.", ".kgggkkbbbkkggk.", ".kggkbbwbbbkggk.", ".kggkbwbbbbkggk.", ".kggkbbbbbbkggk.", ".kgggkkbbbkkggk.",
        ".kdgggkkkkgggdk.", ".kddddddddddddk.", ".kkkkkkkkkkkkkk.", "................"],
    "selfie_stick": [
        "................", "...........kkkk.", "..........kcccck", "..........kc..ck", "..........kcccck", ".........kskkkk.",
        "........ksk.....", ".......ksk......", "......ksk.......", ".....ksk........", "....ksk.........", "...khk..........",
        "..khok..........", ".khhk...........", ".khk............", "..k............."],
    "selfie_camera": [
        ".........kk.....", "........kkkkkkkk", "........klllllgk", "........kgkbbkgk", "........kgkbwkgk", "........kggkkggk",
        "........kkkkkkkk", ".......kskk.....", "......ksk.......", ".....ksk........", "....ksk.........", "...khk..........",
        "..khok..........", ".khhk...........", ".khk............", "..k............."],
}


def colour(letter: str) -> tuple[int, int, int, int]:
    value = COLOURS[letter].lstrip("#")
    return (int(value[0:2], 16), int(value[2:4], 16), int(value[4:6], 16), 255)


if __name__ == "__main__":
    for name, rows in PICTURES.items():
        assert len(rows) == 16 and all(len(row) == 16 for row in rows), name
        picture = Image.new("RGBA", (16, 16))
        for y, row in enumerate(rows):
            for x, letter in enumerate(row):
                if letter != ".":
                    picture.putpixel((x, y), colour(letter))
        picture.save(OUT / f"{name}.png")
        print("wrote", OUT / f"{name}.png")
