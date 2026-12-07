"""Writes everything the HiveMind's blocks and items need besides their Java and their names.

Pictures (16 x 16), models, block states, loot tables and recipes (and any item tag a recipe is
given), for the HiveMind, its four components, the two module casings and the modules. All of it comes
from the tables in this file, so a module is added or a recipe changed here and nowhere else (its
name and tooltip are in lang/en_us.json, and the item itself in hive/HiveModule.java). Run it again
after changing it:
python tools/hivemind_assets.py
"""

import json
import random
from pathlib import Path

from PIL import Image

RESOURCES = Path(__file__).resolve().parent.parent / "src/main/resources"
ASSETS = RESOURCES / "assets/hivecraft"
DATA = RESOURCES / "data/hivecraft"

# ---------------------------------------------------------------------------------------------
# What there is
# ---------------------------------------------------------------------------------------------

GLASS = "hivecraft:reinforced_glass"
ADVANCED = "mekanism:advanced_control_circuit"  # in each of the four components (elite until mod 2.68.0)
ELITE = "mekanism:elite_control_circuit"
COMPONENTS = ["power", "computer", "storage", "peripheral"]

# name: (advanced casing, face colour, glyph colour, the 8 x 8 glyph, signature item, the item either side)
MODULES = {
    "rc": (False, "#E8792B", "#FFFFFF",
           ["..XXXX..", ".X.XX.X.", "X.XXXX.X", "XXX..XXX", "XXX..XXX", "X.XXXX.X", ".X.XX.X.", "..XXXX.."],
           "computercraft:turtle_normal", "computercraft:wireless_modem_normal"),
    "chat": (False, "#E4E4E4", "#33363C",
             [".XXXXXX.", "X......X", "X.X..X.X", "X......X", ".XXXXXX.", "..XX....", ".XX.....", "........"],
             "advancedperipherals:chat_box", "computercraft:speaker"),
    "player": (False, "#6DB82E", "#FFFFFF",
               ["..XXXX..", "..XXXX..", "..XXXX..", "...XX...", ".XXXXXX.", "XXXXXXXX", "XXXXXXXX", "XXXXXXXX"],
               "advancedperipherals:player_detector", "minecraft:observer"),
    "inventory": (False, "#8A5A33", "#FFFFFF",
                  ["........", ".XXXXXX.", "X......X", "XXXXXXXX", "X..XX..X", "X..XX..X", "X......X", "XXXXXXXX"],
                  "hivecraft:backpack_manager", "advancedperipherals:inventory_manager"),
    "storage": (False, "#2E8B45", "#FFFFFF",
                ["XXXXXXXX", "XXXXX.XX", "........", "XXXXXXXX", "XXXXX.XX", "........", "XXXXXXXX", "XXXXX.XX"],
                "advancedperipherals:rs_bridge", "#refinedstorage:exporters"),
    "crafting": (False, "#C9A66B", "#FFFFFF",
                 ["XX.XX.XX", "XX.XX.XX", "........", "XX.XX.XX", "XX.XX.XX", "........", "XX.XX.XX", "XX.XX.XX"],
                 "#refinedstorage:pattern_grids", "#refinedstorage:autocrafters"),
    "energy": (False, "#E0B010", "#FFFFFF",
               ["....XXX.", "...XXX..", "..XXX...", ".XXXXXX.", "...XXX..", "..XXX...", ".XXX....", ".X......"],
               "advancedperipherals:energy_detector", "mekanism:energy_tablet"),
    "colony": (False, "#0F6E56", "#FFFFFF",
               ["...XX...", "..XXXX..", ".XXXXXX.", "XXXXXXXX", ".X....X.", ".X.XX.X.", ".X.XX.X.", ".XXXXXX."],
               "advancedperipherals:colony_integrator", "minecolonies:clipboard"),
    "survey": (False, "#6F7F8F", "#FFFFFF",
               [".XXXX...", "X....X..", "X....X..", "X....X..", ".XXXX...", "....XX..", ".....XX.", "......XX"],
               "advancedperipherals:geo_scanner", "minecraft:map"),
    "mapping": (False, "#178A9E", "#FFFFFF",
                ["XX.XX.XX", "XX.XX.XX", "........", "XX....XX", "XX....XX", "........", "XX.XX.XX", "XX.XX.XX"],
                "minecraft:cartography_table", "minecraft:spyglass"),
    "transit": (False, "#2F4FA8", "#FFFFFF",
                [".X....X.", ".XXXXXX.", ".X....X.", ".X....X.", ".XXXXXX.", ".X....X.", ".X....X.", ".XXXXXX."],
                "create:track_station", "minecraft:detector_rail"),
    "audio": (False, "#E85D75", "#FFFFFF",
              ["..XXXXXX", "..X....X", "..X....X", "..X....X", ".XX...XX", "XXX..XXX", "XXX..XXX", ".X....X."],
              "computercraft:speaker", "minecraft:note_block"),
    "magic": (False, "#5B2A86", "#FFFFFF",
              ["..XXXX..", "...XX...", "...XX...", "..XXXX..", ".XXXXXX.", "XX.XXXXX", "XXXXXXXX", ".XXXXXX."],
              "minecraft:enchanting_table", "minecraft:brewing_stand"),
    "gps": (True, "#4AA8E8", "#FFFFFF",
            ["...XX...", "..XXXX..", ".X....X.", "XX.XX.XX", "XX.XX.XX", ".X....X.", "..XXXX..", "...XX..."],
            "computercraft:wireless_modem_advanced", "minecraft:compass"),
    "ar": (True, "#C546AD", "#FFFFFF",
           ["........", "........", "XXX..XXX", "X.XXXX.X", "X.X..X.X", "XXX..XXX", "........", "........"],
           "advancedperipherals:smart_glasses", "computercraft:monitor_advanced"),
    "automation": (True, "#9FAE1A", "#FFFFFF",
                   ["...XX...", ".X.XX.X.", "..XXXX..", "XXX..XXX", "XXX..XXX", "..XXXX..", ".X.XX.X.", "...XX..."],
                   "create:mechanical_arm", "minecraft:clock"),
    "security": (True, "#D83A3A", "#FFFFFF",
                 ["XXXXXXXX", "X..XX..X", "X..XX..X", "XXXXXXXX", "X..XX..X", ".X.XX.X.", "..XXXX..", "...XX..."],
                 "advancedperipherals:environment_detector", "mffs:focus_matrix"),
    "api": (True, "#7F77DD", "#FFFFFF",
            ["........", "..X..X..", ".X....X.", "X......X", "X......X", ".X....X.", "..X..X..", "........"],
            "computercraft:pocket_computer_advanced", "minecraft:writable_book"),
    "diplomacy": (True, "#E389AE", "#FFFFFF",
                  ["X...X...", "XXX.XXX.", "XXX.XXX.", "X...X...", "X...X...", "X...X...", "X...X...", "........"],
                  "minecraft:lectern", "minecraft:emerald"),
    "recall": (True, "#2CC6A0", "#FFFFFF",
               ["...XX...", "...XX...", ".XXXXXX.", "..XXXX..", "...XX...", "X......X", "X......X", "XXXXXXXX"],
               "mekanism:teleportation_core", "minecraft:ender_eye"),
    "relay": (True, "#343944", "#FFFFFF",
              ["...XX...", "..XXXX..", "..XXXX..", ".XXXXXX.", ".XXXXXX.", "XXXXXXXX", "........", "...XX..."],
              "minecraft:bell", "minecraft:sculk_sensor"),
}

# Each a 3 x 3 grid, "" an empty place, "#..." a tag.
RECIPES = {
    "hivemind": [
        [GLASS, "computercraft:wireless_modem_advanced", GLASS],
        ["hivecraft:hivemind_power_component", "minecraft:soul_lantern", "hivecraft:hivemind_computer_component"],
        ["hivecraft:hivemind_storage_component", "minecraft:sculk_catalyst", "hivecraft:hivemind_peripheral_component"],
    ],
    "hivemind_power_component": [
        [GLASS, ADVANCED, GLASS],
        ["minecraft:lava_bucket", "advancedperipherals:energy_detector", "minecraft:lava_bucket"],
        ["mekanismgenerators:heat_generator"] * 3,
    ],
    "hivemind_computer_component": [
        [GLASS, ADVANCED, GLASS],
        ["computercraft:wired_modem_full", "computercraft:monitor_advanced", "computercraft:wired_modem_full"],
        ["computercraft:computer_normal", "computercraft:computer_advanced", "computercraft:computer_normal"],
    ],
    "hivemind_storage_component": [
        [GLASS, ADVANCED, GLASS],
        ["#refinedstorage:crafting_grids", "#refinedstorage:controllers", "advancedperipherals:rs_bridge"],
        ["refinedstorage:64k_storage_disk", "refinedstorage:disk_drive", "refinedstorage:64k_storage_disk"],
    ],
    "hivemind_peripheral_component": [
        [GLASS, ADVANCED, GLASS],
        ["advancedperipherals:block_reader", "advancedperipherals:player_detector", "advancedperipherals:chat_box"],
        ["advancedperipherals:geo_scanner", "advancedperipherals:colony_integrator", "advancedperipherals:environment_detector"],
    ],
    "module_casing": [
        ["#c:ingots/steel", GLASS, "#c:ingots/steel"],
        [GLASS, "mekanism:advanced_control_circuit", GLASS],
        ["#c:ingots/steel", "computercraft:wired_modem", "#c:ingots/steel"],
    ],
    "advanced_module_casing": [
        ["#c:ingots/gold", ELITE, "#c:ingots/gold"],
        ["mekanism:alloy_reinforced", "hivecraft:module_casing", "mekanism:alloy_reinforced"],
        ["#c:ingots/gold", "#c:ender_pearls", "#c:ingots/gold"],
    ],
}
for _name, (_advanced, _face, _ink, _glyph, _signature, _support) in MODULES.items():
    _casing = "hivecraft:advanced_module_casing" if _advanced else "hivecraft:module_casing"
    RECIPES[_name + "_module"] = [["", _signature, ""], [_support, _casing, _support]]

# The tags the recipes name, each a list of whatever of these the pack has.
TAGS: dict[str, list[str]] = {}

# A recipe is only loaded when the mods its ingredients come from are installed.
OWN = {"minecraft", "c", "hivecraft"}
# Things of our own that only exist with other mods installed.
NEEDS = {"hivecraft:backpack_manager": {"computercraft", "sophisticatedbackpacks"}}

# ---------------------------------------------------------------------------------------------
# Pictures
# ---------------------------------------------------------------------------------------------

OUTLINE = (27, 29, 34)
GUNMETAL = (138, 145, 156)
GOLD = (224, 180, 58)
METAL = [(43, 47, 54), (50, 55, 63), (58, 63, 71), (66, 72, 81)]
BOARD = [(26, 48, 36), (31, 58, 43), (37, 68, 50)]
DARK_GLASS = (20, 26, 32)
GLASS_EDGE = (185, 196, 207)
HEX_ROWS = [(7, 8), (5, 10), (3, 12), (2, 13)] + [(1, 14)] * 8 + [(2, 13), (3, 12), (5, 10), (7, 8)]


def rgb(code: str) -> tuple[int, int, int]:
    return tuple(int(code[i:i + 2], 16) for i in (1, 3, 5))


def shade(colour: tuple[int, int, int], factor: float) -> tuple[int, int, int]:
    """Darker below 1, and above 1 that much of the way to white."""
    if factor > 1:
        return tuple(min(255, round(c + (255 - c) * (factor - 1))) for c in colour)
    return tuple(max(0, round(c * factor)) for c in colour)


def put(picture: Image.Image, x: int, y: int, colour: tuple[int, int, int]) -> None:
    if 0 <= x < 16 and 0 <= y < 16:
        picture.putpixel((x, y), colour + (255,))


def hex_layers() -> list[list[int]]:
    """For each pixel of the cartridge: -1 outside it, 0 its outline, 1 its rim, 2 its face."""
    def inside(x: int, y: int) -> bool:
        return 0 <= y < 16 and HEX_ROWS[y][0] <= x <= HEX_ROWS[y][1]

    around = ((1, 0), (-1, 0), (0, 1), (0, -1))
    layers = [[-1] * 16 for _ in range(16)]
    for y in range(16):
        for x in range(16):
            if inside(x, y):
                layers[y][x] = 2 if all(inside(x + dx, y + dy) for dx, dy in around) else 0
    for y in range(16):
        for x in range(16):
            if layers[y][x] == 2 and any(layers[y + dy][x + dx] == 0 for dx, dy in around):
                layers[y][x] = 1
    for y in range(16):  # a rim pixel found in this pass must not make its neighbour a rim too
        for x in range(16):
            if layers[y][x] == 1 and not any(
                    0 <= y + dy < 16 and 0 <= x + dx < 16 and layers[y + dy][x + dx] == 0 for dx, dy in around):
                layers[y][x] = 2
    return layers


def cartridge(rim: tuple[int, int, int], face: tuple[int, int, int]) -> Image.Image:
    """The hexagonal cartridge every module and casing is: an outline, a metal rim, a face."""
    picture = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    layers = hex_layers()
    for y in range(16):
        for x in range(16):
            layer = layers[y][x]
            if layer == 0:
                put(picture, x, y, OUTLINE)
            elif layer == 1:
                put(picture, x, y, shade(rim, 0.7) if x + y >= 17 else shade(rim, 1.3) if x + y <= 11 else rim)
            elif layer == 2:
                put(picture, x, y, shade(face, 1.25) if y <= 3 else shade(face, 0.8) if y >= 12 else face)
    return picture


def module(advanced: bool, face: str, ink: str, glyph: list[str]) -> Image.Image:
    picture = cartridge(GOLD if advanced else GUNMETAL, rgb(face))
    for y, row in enumerate(glyph):
        for x, mark in enumerate(row):
            if mark == "X":
                put(picture, 4 + x, 4 + y, rgb(ink))
    return picture


def casing(advanced: bool) -> Image.Image:
    """A cartridge with nothing in it: an empty socket, and the four contacts a module sits on."""
    rim = GOLD if advanced else GUNMETAL
    picture = cartridge(rim, (35, 38, 44))
    for x, y in ((6, 6), (9, 6), (6, 9), (9, 9)):
        put(picture, x, y, shade(rim, 0.85))
    for x in range(7, 9):
        for y in range(7, 9):
            put(picture, x, y, (22, 24, 29))
    return picture


def metal(seed: int, darker: float = 1.0) -> Image.Image:
    dice = random.Random(seed)
    picture = Image.new("RGBA", (16, 16))
    for x in range(16):
        for y in range(16):
            put(picture, x, y, shade(dice.choices(METAL, weights=[2, 5, 4, 1])[0], darker))
    return picture


def frame(picture: Image.Image, colour: tuple[int, int, int] = OUTLINE) -> None:
    for i in range(16):
        for at in ((i, 0), (i, 15), (0, i), (15, i)):
            put(picture, *at, colour)


def socket(picture: Image.Image, left: int, top: int) -> None:
    """The small hexagonal socket a component joins the HiveMind by, 6 wide and 4 high."""
    for x, y in ((1, 0), (2, 0), (3, 0), (4, 0), (0, 1), (5, 1), (0, 2), (5, 2), (1, 3), (2, 3), (3, 3), (4, 3)):
        put(picture, left + x, top + y, GUNMETAL)
    for x in range(1, 5):
        for y in (1, 2):
            put(picture, left + x, top + y, (22, 24, 29))


def component_side() -> Image.Image:
    picture = metal(11)
    frame(picture)
    for at in ((2, 2), (13, 2), (2, 13), (13, 13)):  # rivets
        put(picture, *at, GUNMETAL)
    for x in range(2, 14):  # the seam under the glass half
        put(picture, x, 8, OUTLINE)
    socket(picture, 5, 10)
    return picture


def component_top() -> Image.Image:
    dice = random.Random(12)
    picture = Image.new("RGBA", (16, 16))
    for x in range(16):
        for y in range(16):
            put(picture, x, y, dice.choice(BOARD))
    trace = (127, 191, 143)
    for x in range(2, 9):
        put(picture, x, 3, trace)
    for y in range(3, 8):
        put(picture, 8, y, trace)
    for x in range(8, 14):
        put(picture, x, 7, trace)
    for x in range(3, 12):
        put(picture, x, 11, trace)
    for y in range(11, 14):
        put(picture, 11, y, trace)
    for at in ((2, 3), (13, 7), (3, 11), (11, 13), (5, 6), (12, 3)):  # solder pads
        put(picture, *at, GOLD)
    for x in range(6, 10):  # the chip
        for y in range(8, 11):
            put(picture, x, y, (22, 24, 29))
    frame(picture, METAL[1])
    return picture


def component_front(name: str) -> Image.Image:
    """The face that tells the four apart: a circuit strip, a window with the component's workings, a socket."""
    dice = random.Random(sum(map(ord, name)))
    picture = metal(13)
    frame(picture)
    for x in range(1, 15):  # the circuit strip
        put(picture, x, 1, BOARD[1])
        put(picture, x, 2, BOARD[0])
    for x in (2, 3, 4, 7, 8, 11, 12, 13):
        put(picture, x, 1, (127, 191, 143))
    for x in range(2, 14):  # the window: rows 4 to 10
        for y in range(4, 11):
            edge = x in (2, 13) or y in (4, 10)
            put(picture, x, y, GLASS_EDGE if edge else DARK_GLASS)
    if name == "power":
        for x in range(3, 13):
            for y in range(5, 10):
                put(picture, x, y, dice.choices([(232, 121, 43), (194, 65, 12), (250, 199, 117)], weights=[6, 3, 1])[0])
        for x in range(2, 14):  # the heat coils
            put(picture, x, 12 if x % 2 else 13, (239, 159, 39))
    elif name == "computer":
        for y, length in ((5, 6), (6, 9), (7, 4), (8, 7)):
            for x in range(3, 3 + length):
                put(picture, x, y, (79, 216, 232))
        put(picture, 3, 9, (200, 245, 250))  # the cursor
        socket(picture, 5, 11)
    elif name == "storage":
        for y, lit in ((5, (True, False)), (7, (False, True)), (9, (True, True))):
            for left, on in zip((3, 8), lit):
                for x in range(left, left + 4):
                    put(picture, x, y, (70, 76, 86))
                put(picture, left + 4, y, (91, 227, 106) if on else (47, 90, 52))
        socket(picture, 5, 11)
    elif name == "peripheral":
        for x, y in ((4, 9), (4, 8), (5, 7), (6, 6), (7, 5), (8, 5), (9, 6), (10, 7), (11, 8), (11, 9)):  # the dome
            put(picture, x, y, (175, 169, 236))
        for x in (7, 8):
            for y in (7, 8):
                put(picture, x, y, (127, 119, 221))
        put(picture, 8, 7, (238, 237, 254))  # the eye
        socket(picture, 5, 11)
    return picture


def hivemind_side(active: bool) -> Image.Image:
    """The HiveMind from the side, as the model cuts it: cap (rows 0-2), tank (3-10), plinth (11-15)."""
    picture = metal(21)
    for x in range(16):  # the cap
        put(picture, x, 0, shade(METAL[3], 1.2))
        put(picture, x, 2, OUTLINE)
    for x in range(2, 14):  # the tank
        for y in range(3, 11):
            edge = x in (2, 13)
            put(picture, x, y, GLASS_EDGE if edge else (20, 48, 28) if active else DARK_GLASS)
    core = (124, 252, 106) if active else (42, 47, 54)
    halo = (47, 122, 53) if active else (30, 35, 41)
    for x, y in ((6, 4), (7, 4), (8, 4), (9, 4), (5, 5), (10, 5), (5, 6), (10, 6), (6, 7), (7, 7), (8, 7), (9, 7)):
        put(picture, x, y, halo)
    for x in range(6, 10):
        for y in (5, 6):
            put(picture, x, y, core)
    if active:
        put(picture, 7, 5, (214, 255, 205))
    for x in range(3, 13):  # the band the modules' cells sit in
        put(picture, x, 9, (35, 38, 44))
        put(picture, x, 10, OUTLINE)
    for x in (3, 5, 7, 9, 11):  # the cells: dark until a module lights one
        put(picture, x, 9, METAL[2])
        put(picture, x + 1, 9, METAL[2])
    for x in range(16):  # the plinth: a cage
        put(picture, x, 11, shade(METAL[3], 1.2))
        put(picture, x, 15, OUTLINE)
        for y in range(12, 15):
            put(picture, x, y, GUNMETAL if x % 3 == 1 else (18, 20, 24))
    return picture


def hivemind_top() -> Image.Image:
    picture = metal(22)
    frame(picture)
    for i in range(3, 13):
        for at in ((i, 3), (i, 12), (3, i), (12, i)):
            put(picture, *at, OUTLINE)
    for x in range(6, 10):
        for y in range(6, 10):
            put(picture, x, y, GUNMETAL)
    return picture


def hivemind_aerial(active: bool) -> Image.Image:
    """The mast (columns 7-8, rows 6-15) and the knob on it (columns 6-9, rows 2-5), read by the model's own uv."""
    picture = Image.new("RGBA", (16, 16))
    for x in range(16):
        for y in range(16):
            put(picture, x, y, GUNMETAL if x % 2 else shade(GUNMETAL, 0.8))
    knob = (124, 252, 106) if active else (90, 96, 106)
    for x in range(6, 10):
        for y in range(2, 6):
            put(picture, x, y, shade(knob, 0.75) if x in (6, 9) or y in (2, 5) else knob)
    return picture


# ---------------------------------------------------------------------------------------------
# Models, block states, loot tables, recipes, tags
# ---------------------------------------------------------------------------------------------

def write(path: Path, content: dict) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(content, indent=2) + "\n", encoding="utf-8", newline="\n")


def save(picture: Image.Image, kind: str, name: str) -> None:
    path = ASSETS / "textures" / kind / (name + ".png")
    path.parent.mkdir(parents=True, exist_ok=True)
    picture.save(path)


def flat_item(name: str) -> None:
    write(ASSETS / "models/item" / (name + ".json"),
          {"parent": "minecraft:item/generated", "textures": {"layer0": "hivecraft:item/" + name}})


def drops_itself(name: str) -> None:
    write(DATA / "loot_table/blocks" / (name + ".json"), {
        "type": "minecraft:block",
        "pools": [{
            "rolls": 1,
            "bonus_rolls": 0,
            "entries": [{"type": "minecraft:item", "name": "hivecraft:" + name}],
            "conditions": [{"condition": "minecraft:survives_explosion"}],
        }],
        "random_sequence": "hivecraft:blocks/" + name,
    })


def hivemind_models() -> None:
    def sides(texture: str, uv: list[int] | None = None) -> dict:
        face = {"texture": texture} if uv is None else {"texture": texture, "uv": uv}
        return {side: dict(face) for side in ("north", "east", "south", "west")}

    write(ASSETS / "models/block/hivemind_base.json", {
        "parent": "minecraft:block/block",
        "textures": {"particle": "#side"},
        "elements": [
            {"from": [0, 0, 0], "to": [16, 5, 16],  # the plinth
             "faces": {**sides("#side"), "up": {"texture": "#top"}, "down": {"texture": "#bottom", "cullface": "down"}}},
            {"from": [2, 5, 2], "to": [14, 13, 14], "faces": sides("#side")},  # the tank
            {"from": [1, 13, 1], "to": [15, 16, 15],  # the cap
             "faces": {**sides("#side"), "up": {"texture": "#top"}, "down": {"texture": "#bottom"}}},
            {"from": [7, 16, 7], "to": [9, 26, 9], "faces": sides("#aerial", [7, 6, 9, 16])},  # the mast
            {"from": [6, 26, 6], "to": [10, 29, 10],  # the knob
             "faces": {**sides("#aerial", [6, 2, 10, 5]),
                       "up": {"texture": "#aerial", "uv": [6, 2, 10, 6]}, "down": {"texture": "#aerial", "uv": [6, 2, 10, 6]}}},
        ],
        "display": {  # it stands nearly two blocks tall: drawn smaller where a block is drawn whole
            "gui": {"rotation": [30, 225, 0], "translation": [0, -2.5, 0], "scale": [0.42, 0.42, 0.42]},
            "ground": {"rotation": [0, 0, 0], "translation": [0, 2, 0], "scale": [0.2, 0.2, 0.2]},
            "fixed": {"rotation": [0, 0, 0], "translation": [0, -2.5, 0], "scale": [0.36, 0.36, 0.36]},
        },
    })
    for name, lit in (("hivemind", ""), ("hivemind_active", "_active")):
        write(ASSETS / "models/block" / (name + ".json"), {
            "parent": "hivecraft:block/hivemind_base",
            "textures": {
                "side": "hivecraft:block/hivemind_side" + lit,
                "top": "hivecraft:block/hivemind_top",
                "bottom": "hivecraft:block/hivemind_component_bottom",
                "aerial": "hivecraft:block/hivemind_aerial" + lit,
            },
        })
    write(ASSETS / "blockstates/hivemind.json", {"variants": {
        "active=false": {"model": "hivecraft:block/hivemind"},
        "active=true": {"model": "hivecraft:block/hivemind_active"},
    }})
    write(ASSETS / "models/item/hivemind.json", {"parent": "hivecraft:block/hivemind_active"})


def component_models(name: str) -> None:
    block = "hivemind_" + name + "_component"
    write(ASSETS / "models/block" / (block + ".json"), {
        "parent": "minecraft:block/orientable_with_bottom",
        "textures": {
            "top": "hivecraft:block/hivemind_component_top",
            "bottom": "hivecraft:block/hivemind_component_bottom",
            "side": "hivecraft:block/hivemind_component_side",
            "front": "hivecraft:block/" + block + "_front",
        },
    })
    model = "hivecraft:block/" + block
    write(ASSETS / "blockstates" / (block + ".json"), {"variants": {
        "facing=north": {"model": model},
        "facing=east": {"model": model, "y": 90},
        "facing=south": {"model": model, "y": 180},
        "facing=west": {"model": model, "y": 270},
    }})
    write(ASSETS / "models/item" / (block + ".json"), {"parent": model})


def recipe(name: str, grid: list[list[str]]) -> None:
    letters: dict[str, str] = {}
    pattern = []
    for row in grid:
        line = ""
        for ingredient in row:
            if not ingredient:
                line += " "
                continue
            if ingredient not in letters:
                letters[ingredient] = "ABCDEFGHI"[len(letters)]
            line += letters[ingredient]
        pattern.append(line)
    mods = {ingredient.lstrip("#").split(":")[0] for ingredient in letters} - OWN
    for ingredient in letters:
        mods |= NEEDS.get(ingredient, set())
    mods = sorted(mods)
    content: dict = {}
    if mods:
        content["neoforge:conditions"] = [{"type": "neoforge:mod_loaded", "modid": mod} for mod in mods]
    content.update({
        # the HiveMind's components are made by a player's hand only (HandCraftedRecipe)
        "type": "hivecraft:hand_crafted" if name.endswith("_component") else "minecraft:crafting_shaped",
        "category": "misc",
        "pattern": pattern,
        "key": {letter: ({"tag": ingredient[1:]} if ingredient.startswith("#") else {"item": ingredient})
                for ingredient, letter in letters.items()},
        "result": {"id": "hivecraft:" + name, "count": 1},
    })
    write(DATA / "recipe" / (name + ".json"), content)


def main() -> None:
    save(hivemind_side(False), "block", "hivemind_side")
    save(hivemind_side(True), "block", "hivemind_side_active")
    save(hivemind_top(), "block", "hivemind_top")
    save(hivemind_aerial(False), "block", "hivemind_aerial")
    save(hivemind_aerial(True), "block", "hivemind_aerial_active")
    save(component_side(), "block", "hivemind_component_side")
    save(component_top(), "block", "hivemind_component_top")
    bottom = metal(14, 0.8)
    frame(bottom)
    save(bottom, "block", "hivemind_component_bottom")
    hivemind_models()
    drops_itself("hivemind")
    for name in COMPONENTS:
        save(component_front(name), "block", "hivemind_" + name + "_component_front")
        component_models(name)
        drops_itself("hivemind_" + name + "_component")

    for name, advanced in (("module_casing", False), ("advanced_module_casing", True)):
        save(casing(advanced), "item", name)
        flat_item(name)
    for name, (advanced, face, ink, glyph, _signature, _support) in MODULES.items():
        save(module(advanced, face, ink, glyph), "item", name + "_module")
        flat_item(name + "_module")

    for name, grid in RECIPES.items():
        recipe(name, grid)
    for name, values in TAGS.items():
        write(DATA / "tags/item" / (name + ".json"),
              {"replace": False, "values": [{"id": value, "required": False} for value in values]})


if __name__ == "__main__":
    main()
