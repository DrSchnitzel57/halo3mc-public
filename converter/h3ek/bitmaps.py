"""Kit bitmaps to the game's texture file, without recompressing or repainting anything.

The blocks Bungie shipped are copied as they are (BC1/2/3/5 or plain pixels, with the artists' own
mip levels); the game unpacks them when it uploads the texture. One file is written per kit bitmap,
so a map shared by twenty materials is stored once.

``H3TX``, little endian::

    char[4] magic   u8 version   u8 kind   u8 curve   u8 usage   u32 images
    per image: u16 width, height, layers   u8 mips   u8 format   u32 offset, size
    pixel data (offsets count from the end of the image table)

``kind``: 0 flat, 1 volume, 2 cube (six layers), 3 array.  ``curve``: 0/1/2/5 stored for the eye
(about gamma 2.2), 3 stored linear.  ``bc5`` and ``v8u8`` normal maps are signed: zero is flat.  Layers are stored one after another, each with its whole mip
chain.
"""
from __future__ import annotations

import struct

from converter.h3ek.tagfile import TagFile

MAGIC = b"H3TX"
VERSION = 1
FLAT, VOLUME, CUBE, ARRAY = range(4)
#: Kit pixel format -> (bytes per block, block edge, name).
FORMATS = {
    0: (1, 1, "a8"), 1: (1, 1, "y8"), 2: (1, 1, "ay8"), 3: (2, 1, "a8y8"), 9: (2, 1, "a4r4g4b4"),
    10: (4, 1, "x8r8g8b8"), 11: (4, 1, "a8r8g8b8"), 14: (8, 4, "bc1"), 15: (16, 4, "bc2"),
    16: (16, 4, "bc3"), 22: (2, 1, "v8u8"), 25: (8, 1, "rgba16f"), 33: (16, 4, "bc5"),
}


def level_size(fmt: int, width: int, height: int) -> int:
    size, edge, _ = FORMATS[fmt]
    return max(1, (width + edge - 1) // edge) * max(1, (height + edge - 1) // edge) * size


def chain_size(fmt: int, width: int, height: int, mips: int) -> int:
    return sum(level_size(fmt, max(1, width >> m), max(1, height >> m)) for m in range(mips))


def convert(tag: bytes) -> bytes:
    """The ``H3TX`` bytes for one ``.bitmap`` tag."""
    root = TagFile(tag).root
    pixels = bytes(root["processed pixel data"])
    table, data, at, kind, curve = [], [], 0, FLAT, 0
    for image in root["bitmaps"]:
        fmt, width, height = image["format"], image["width"], image["height"]
        if fmt not in FORMATS:
            raise ValueError(f"unhandled pixel format {fmt}")
        kind, curve = image["type"], image["curve"]
        layers = 6 if kind == CUBE else max(1, image["depth"])
        mips = image["mipmap count"] + 1
        start = image["pixels offset"]
        # A few tags promise more levels than they carry; keep the ones that are there.
        while mips > 1 and start + chain_size(fmt, width, height, mips) * layers > len(pixels):
            mips -= 1
        size = chain_size(fmt, width, height, mips) * layers
        blob = pixels[start:start + size]
        if len(blob) != size:
            raise ValueError(f"{len(blob)} of {size} pixel bytes present")
        if kind == CUBE:
            # The kit has all six sides of one level together, in the order +x +y -x -y +z -z; a file here has each side with
            # its levels, in the order graphics cards want: +x -x +y -y +z -z.
            sizes = [level_size(fmt, max(1, width >> m), max(1, height >> m)) for m in range(mips)]
            starts = [sum(sizes[:m]) * 6 for m in range(mips)]
            blob = b"".join(blob[starts[m] + sizes[m] * side:starts[m] + sizes[m] * (side + 1)] for side in (0, 2, 1, 3, 4, 5) for m in range(mips))
        table.append(struct.pack("<3H2B2I", width, height, layers, mips, fmt, at, size))
        data.append(blob)
        at += size
    if not table:
        raise ValueError("bitmap without images")
    head = MAGIC + struct.pack("<4BI", VERSION, kind, curve, min(root.get("Usage") or 0, 255), len(table))
    return head + b"".join(table) + b"".join(data)


def photo(picture) -> bytes:
    """The ``H3TX`` bytes for a picture that is no tag, with levels down to where it's a smudge."""
    from PIL import Image
    picture = picture.convert("RGB")
    width, height, data, mips = *picture.size, [], 0
    while min(width >> mips, height >> mips) >= 8:
        small = picture.resize((width >> mips, height >> mips), Image.LANCZOS) if mips else picture
        data.append(small.convert("RGBA").tobytes("raw", "BGRA"))
        mips += 1
    blob = b"".join(data)
    return MAGIC + struct.pack("<4BI", VERSION, FLAT, 0, 0, 1) + struct.pack("<3H2B2I", width, height, 1, mips, 11, 0, len(blob)) + blob


# --------------------------------------------------------------------------- decoding (previews, tests)

def images(data: bytes) -> list[dict]:
    """The image table of an ``H3TX`` file, with ``pixels`` still packed."""
    if data[:4] != MAGIC:
        raise ValueError("not an H3TX file")
    _version, kind, curve, usage, count = struct.unpack_from("<4BI", data, 4)
    base, out = 12 + 16 * count, []
    for i in range(count):
        width, height, layers, mips, fmt, at, size = struct.unpack_from("<3H2B2I", data, 12 + 16 * i)
        out.append({"width": width, "height": height, "layers": layers, "mips": mips, "format": fmt,
                    "kind": kind, "curve": curve, "usage": usage, "pixels": data[base + at:base + at + size]})
    return out


def _bc1_colours(block, np, alpha: bool):
    c0, c1 = block[:, 0].astype(np.int32), block[:, 1].astype(np.int32)

    def rgb(c):
        r, g, b = c >> 11, (c >> 5) & 63, c & 31
        return np.stack([(r << 3) | (r >> 2), (g << 2) | (g >> 4), (b << 3) | (b >> 2)], 1)

    a, b = rgb(c0), rgb(c1)
    four = (c0 > c1)[:, None] | (not alpha)
    p2 = np.where(four, (2 * a + b) // 3, (a + b) // 2)
    p3 = np.where(four, (a + 2 * b) // 3, 0)
    palette = np.stack([a, b, p2, p3], 1)
    opaque = np.ones((len(c0), 4), np.int32) * 255
    opaque[:, 3] = np.where(four[:, 0], 255, 0)
    bits = block[:, 2].astype(np.uint32) | (block[:, 3].astype(np.uint32) << 16)
    index = (bits[:, None] >> (2 * np.arange(16, dtype=np.uint32))) & 3
    rows = np.arange(len(c0))[:, None]
    return palette[rows, index], opaque[rows, index]


def _bc4(block, np, signed: bool = False):
    ends = block[:, :2].astype(np.int8) if signed else block[:, :2]
    low, high = (-127, 127) if signed else (0, 255)
    a, b = ends[:, 0].astype(np.int32), ends[:, 1].astype(np.int32)
    palette = np.zeros((len(a), 8), np.int32)
    palette[:, 0], palette[:, 1] = a, b
    eight = a > b
    for i in range(1, 7):
        palette[:, i + 1] = np.where(eight, np.rint(((7 - i) * a + i * b) / 7),
                                     np.rint(((5 - i) * a + i * b) / 5) if i < 5 else (low if i == 5 else high))
    bits = np.zeros(len(a), np.uint64)
    for i in range(6):
        bits |= block[:, 2 + i].astype(np.uint64) << np.uint64(8 * i)
    index = (bits[:, None] >> (np.uint64(3) * np.arange(16, dtype=np.uint64))) & np.uint64(7)
    return palette[np.arange(len(a))[:, None], index.astype(np.int64)]


def decode(image: dict, layer: int = 0, mip: int = 0):
    """RGBA8 pixels of one level as a numpy array. Two-channel normal maps fill in blue."""
    import numpy as np

    fmt, width, height = image["format"], image["width"], image["height"]
    at = chain_size(fmt, width, height, image["mips"]) * layer + (chain_size(fmt, width, height, mip) if mip else 0)
    w, h = max(1, width >> mip), max(1, height >> mip)
    raw = image["pixels"][at:at + level_size(fmt, w, h)]
    out = np.zeros((h, w, 4), np.uint8)
    out[..., 3] = 255
    if fmt in (14, 15, 16, 33):
        bw, bh = max(1, (w + 3) // 4), max(1, (h + 3) // 4)
        n = bw * bh
        full = np.zeros((n, 16, 4), np.int32)
        if fmt == 14:
            full[..., :3], full[..., 3] = _bc1_colours(np.frombuffer(raw, "<u2").reshape(n, 4), np, True)
        elif fmt == 33:
            half = np.frombuffer(raw, np.uint8).reshape(n, 16)
            full[..., 0] = _bc4(half[:, :8], np, True) + 128
            full[..., 1] = _bc4(half[:, 8:], np, True) + 128
            x, y = (full[..., 0] - 128) / 127.0, (full[..., 1] - 128) / 127.0
            full[..., 2] = np.sqrt(np.clip(1 - x * x - y * y, 0, 1)) * 127.5 + 127.5
            full[..., 3] = 255
        else:
            words = np.frombuffer(raw, "<u2").reshape(n, 8)
            full[..., :3], _ = _bc1_colours(words[:, 4:], np, False)
            if fmt == 16:
                full[..., 3] = _bc4(np.frombuffer(raw, np.uint8).reshape(n, 16)[:, :8], np)
            else:
                bits = np.frombuffer(raw, "<u8").reshape(n, 2)[:, 0]
                full[..., 3] = ((bits[:, None] >> (np.uint64(4) * np.arange(16, dtype=np.uint64)))
                                & np.uint64(15)).astype(np.int32) * 17
        grid = full.reshape(bh, bw, 4, 4, 4).transpose(0, 2, 1, 3, 4).reshape(bh * 4, bw * 4, 4)
        return grid[:h, :w].astype(np.uint8)
    if fmt in (0, 1, 2):
        v = np.frombuffer(raw, np.uint8).reshape(h, w)
        out[..., :3] = 255 if fmt == 0 else v[..., None]
        if fmt != 1:
            out[..., 3] = v
    elif fmt == 3:
        v = np.frombuffer(raw, np.uint8).reshape(h, w, 2)
        out[..., :3], out[..., 3] = v[..., :1], v[..., 1]
    elif fmt == 9:
        v = np.frombuffer(raw, "<u2").reshape(h, w).astype(np.int32)
        for i, shift in enumerate((8, 4, 0, 12)):
            out[..., i] = ((v >> shift) & 15) * 17
    elif fmt in (10, 11):
        v = np.frombuffer(raw, np.uint8).reshape(h, w, 4)
        out[..., 0], out[..., 1], out[..., 2] = v[..., 2], v[..., 1], v[..., 0]
        if fmt == 11:
            out[..., 3] = v[..., 3]
    elif fmt == 22:
        v = np.frombuffer(raw, np.int8).reshape(h, w, 2).astype(np.int32) + 128
        out[..., 0], out[..., 1] = v[..., 0], v[..., 1]
        x, y = (v[..., 0] - 128) / 127.0, (v[..., 1] - 128) / 127.0
        out[..., 2] = np.clip(np.sqrt(np.clip(1 - x * x - y * y, 0, 1)) * 127.5 + 127.5, 0, 255)
    elif fmt == 25:
        v = np.frombuffer(raw, "<f2").reshape(h, w, 4)
        out[...] = np.clip(v * 255, 0, 255)
    return out
