"""A flag in the colours of Minecraft's wool.

A flag is a banner, and a banner is made of wool: so every pixel of a flag is one of the sixteen wool
colours (WOOL), or clear. Whatever picture is sent as a flag is brought to that here (woolen) before it is
kept: each pixel becomes the wool nearest its colour, and one less than half solid becomes clear. The Team
page does the same in the browser to show the flag before it is saved (frontend/src/wool.ts, the same
colours and the same measure of nearness), so what was approved there comes through here unchanged.

A PNG is read and written here with nothing but zlib: every colour type and bit depth, but not an
interlaced one, which no browser's canvas makes.
"""

import struct
import zlib

# the sixteen wools, in the order of the game's dyes: name, red, green, blue
WOOL: list[tuple[str, int, int, int]] = [
    ("white", 0xE9, 0xEC, 0xEC), ("orange", 0xF0, 0x76, 0x13), ("magenta", 0xBD, 0x44, 0xB3), ("light_blue", 0x3A, 0xAF, 0xD9),
    ("yellow", 0xF8, 0xC6, 0x27), ("lime", 0x70, 0xB9, 0x19), ("pink", 0xED, 0x8D, 0xAC), ("gray", 0x3E, 0x44, 0x47),
    ("light_gray", 0x8E, 0x8E, 0x86), ("cyan", 0x15, 0x89, 0x91), ("purple", 0x79, 0x2A, 0xAC), ("blue", 0x35, 0x39, 0x9D),
    ("brown", 0x72, 0x47, 0x28), ("green", 0x54, 0x6D, 0x1B), ("red", 0xA1, 0x27, 0x22), ("black", 0x14, 0x15, 0x19),
]
SIGNATURE = b"\x89PNG\r\n\x1a\n"
CLEAR = (0, 0, 0, 0)
# how many samples a pixel has, by the PNG's colour type: grey, colour, palette, grey with alpha, colour with alpha
SAMPLES = {0: 1, 2: 3, 3: 1, 4: 2, 6: 4}
DEPTHS = {0: (1, 2, 4, 8, 16), 2: (8, 16), 3: (1, 2, 4, 8), 4: (8, 16), 6: (8, 16)}

Pixel = tuple[int, int, int, int]


def nearest(red: int, green: int, blue: int) -> int:
    """The number of the wool nearest a colour: by the "redmean" measure, which weighs the three as an eye
    does, in whole numbers so the browser comes to the same one. Of two as near, the first."""
    best, least = 0, None
    for index, (_, r, g, b) in enumerate(WOOL):
        mean = (red + r) // 2
        far = (((512 + mean) * (red - r) ** 2) >> 8) + 4 * (green - g) ** 2 + (((767 - mean) * (blue - b) ** 2) >> 8)
        if least is None or far < least:
            best, least = index, far
    return best


def decoded(data: bytes) -> tuple[int, int, list[Pixel]]:
    """A PNG's width, height and pixels (red, green, blue, alpha: 0 to 255 each), row by row. ValueError
    for what is not a PNG this reads."""
    if not data.startswith(SIGNATURE):
        raise ValueError("not a PNG")
    header, palette, clear, packed, at = None, b"", None, [], len(SIGNATURE)
    while at + 8 <= len(data):
        length, kind = struct.unpack(">I4s", data[at:at + 8])
        body = data[at + 8:at + 8 + length]
        if len(body) < length:
            raise ValueError("cut short")
        at += 12 + length  # its length and name, itself, and its check
        if kind == b"IHDR":
            header = struct.unpack(">IIBBBBB", body[:13]) if length >= 13 else None
        elif kind == b"PLTE":
            palette = body
        elif kind == b"tRNS":
            clear = body
        elif kind == b"IDAT":
            packed.append(body)
        elif kind == b"IEND":
            break
    if header is None:
        raise ValueError("no header")
    width, height, depth, colour, _, _, interlaced = header
    if colour not in SAMPLES or depth not in DEPTHS[colour] or interlaced or not 0 < width <= 4096 or not 0 < height <= 4096:
        raise ValueError("not a kind of PNG this reads")
    samples = SAMPLES[colour]
    step = max(1, samples * depth // 8)  # the bytes of a pixel, as the filters count them
    line = (width * samples * depth + 7) // 8
    unpacker = zlib.decompressobj()
    try:
        raw = unpacker.decompress(b"".join(packed), height * (line + 1))  # no more than the picture is: a small file cannot unfold into a huge one
    except zlib.error as problem:
        raise ValueError("its pixels cannot be read") from problem
    if len(raw) < height * (line + 1):
        raise ValueError("cut short")

    rows, above = [], bytearray(line)
    for y in range(height):
        how, row = raw[y * (line + 1)], bytearray(raw[y * (line + 1) + 1:(y + 1) * (line + 1)])
        for x in range(line):
            left = row[x - step] if x >= step else 0
            up = above[x]
            corner = above[x - step] if x >= step else 0
            if how == 1:
                row[x] = (row[x] + left) & 255
            elif how == 2:
                row[x] = (row[x] + up) & 255
            elif how == 3:
                row[x] = (row[x] + (left + up) // 2) & 255
            elif how == 4:
                guess = left + up - corner
                near = min((abs(guess - left), 0, left), (abs(guess - up), 1, up), (abs(guess - corner), 2, corner))
                row[x] = (row[x] + near[2]) & 255
            elif how != 0:
                raise ValueError("its pixels cannot be read")
        rows.append(row)
        above = row

    def values(row: bytearray) -> list[int]:
        """A row's samples as the file has them, whatever their depth."""
        if depth == 8:
            return list(row)
        if depth == 16:
            return [(row[i] << 8) | row[i + 1] for i in range(0, len(row), 2)]
        return [(row[(i * depth) // 8] >> (8 - depth - (i * depth) % 8)) & ((1 << depth) - 1) for i in range(width * samples)]

    most = (1 << depth) - 1
    byte = lambda value: value * 255 // most  # noqa: E731
    pixels: list[Pixel] = []
    for row in rows:
        got = values(row)
        for x in range(width):
            one = got[x * samples:(x + 1) * samples]
            if colour == 3:
                if one[0] * 3 + 2 >= len(palette):
                    raise ValueError("a colour that is not in its palette")
                alpha = clear[one[0]] if clear is not None and one[0] < len(clear) else 255
                pixels.append((palette[one[0] * 3], palette[one[0] * 3 + 1], palette[one[0] * 3 + 2], alpha))
            elif colour == 0:
                alpha = 0 if clear is not None and len(clear) >= 2 and one[0] == struct.unpack(">H", clear[:2])[0] else 255
                pixels.append((byte(one[0]),) * 3 + (alpha,))
            elif colour == 2:
                alpha = 0 if clear is not None and len(clear) >= 6 and tuple(one) == struct.unpack(">HHH", clear[:6]) else 255
                pixels.append((byte(one[0]), byte(one[1]), byte(one[2]), alpha))
            elif colour == 4:
                pixels.append((byte(one[0]),) * 3 + (byte(one[1]),))
            else:
                pixels.append((byte(one[0]), byte(one[1]), byte(one[2]), byte(one[3])))
    return width, height, pixels


def encoded(width: int, height: int, pixels: list[Pixel]) -> bytes:
    """A PNG of these pixels: eight bits each of red, green, blue and alpha."""
    def chunk(kind: bytes, body: bytes) -> bytes:
        return struct.pack(">I", len(body)) + kind + body + struct.pack(">I", zlib.crc32(kind + body))

    raw = b"".join(b"\x00" + bytes(value for pixel in pixels[y * width:(y + 1) * width] for value in pixel) for y in range(height))
    return SIGNATURE + chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0)) + chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b"")


def of_wool(pixel: Pixel) -> Pixel:
    """A pixel as a flag has it: the nearest wool, or clear where it is less than half solid."""
    if pixel[3] < 128:
        return CLEAR
    return WOOL[nearest(*pixel[:3])][1:] + (255,)


def woolen(data: bytes) -> bytes:
    """A PNG picture with every pixel brought to a wool colour or to clear. ValueError for what cannot be read."""
    width, height, pixels = decoded(data)
    return encoded(width, height, [of_wool(pixel) for pixel in pixels])


def is_woolen(data: bytes) -> bool:
    """Whether every pixel of a PNG is a wool colour or clear already."""
    return all(pixel == of_wool(pixel) for pixel in decoded(data)[2])
