"""What of a level can be walked on, as the file ``MapGround`` reads::

      "HGN2" u32 header length, header (json), corners f32x3, triangles: material u8 and flags u8 of each,
      blocks with a face nobody painted: places i16x3 of all, then the number of that face u8 of all,
      columns of blocks over one chunk: x i16, z i16, where u32 and how long u32 of each, and then those, zlib each::

          u16 how many bricks, for each: its height i16 and what fills it u16 (65535: its own blocks follow),
          4096 u16 for each of those

  A brick is 16 blocks a side; blocks go along x, then z, then y. A block is 0 for air, 65534 for air beyond the end of the
  level, or 1 + kind * shapes + shape.
"""
from __future__ import annotations

import json
import struct
import zlib

import numpy as np

from converter.h3ek import forms, masonry

BRICK = 16
#: What is known of a place: it is open, it only fills up what lies behind something, or it is seen.
OPEN, FILLER, SEEN = 1, 2, 3
OWN = 65535
#: Nothing, and nobody may ever get there.
END = 65534
#: There is nothing behind something, but it is no end of the level either.
HOLLOW = 4
#: So many blocks thick is whatever has nothing behind it.
THICK = 4


def known(build: masonry.Masonry) -> np.ndarray:
    """What is known of each place of a part of a level."""
    kinds = np.where(build.grid > 0, FILLER, np.where(build.open, OPEN, 0)).astype(np.uint8)
    faced = np.zeros(build.size, bool)
    faced.reshape(-1)[build.bits_cell] = True
    return np.where(faced & (build.grid > 0) & ~build.deep, SEEN, kinds)


class Bricks:
    """Blocks, put together from parts that may overlap."""

    def __init__(self) -> None:
        self.blocks: dict[tuple[int, int, int], np.ndarray] = {}
        self.kinds: dict[tuple[int, int, int], np.ndarray] = {}

    def add(self, low: np.ndarray, blocks: np.ndarray, kinds: np.ndarray | None = None) -> None:
        """
        Something seen in one part stays, and so does what is open in one; what only fills up what is behind gives way.

        :param blocks: by x, y, z from ``low``
        :param kinds: what is known of each; None when there is only one part
        """
        low = np.asarray(low)
        first, last = np.floor_divide(low, BRICK), np.floor_divide(low + blocks.shape - 1, BRICK)
        for key in np.ndindex(*(last - first + 1)):
            key = tuple(int(v) for v in np.add(key, first))
            at = np.array(key) * BRICK
            a, b = np.maximum(at, low), np.minimum(at + BRICK, low + blocks.shape)
            own = tuple(slice(*r) for r in zip(a - low, b - low))
            kind = kinds[own] if kinds is not None else np.where(blocks[own] > 0, SEEN, 0)
            if not kind.any():
                continue
            if key not in self.blocks:
                self.blocks[key], self.kinds[key] = np.zeros((BRICK,) * 3, np.uint16), np.zeros((BRICK,) * 3, np.uint8)
            to = tuple(slice(*r) for r in zip(a - at, b - at))
            known = self.kinds[key][to]
            better = (kind == SEEN) & (known != SEEN) | (kind == OPEN) & (known != SEEN) | (kind == FILLER) & (known == 0)
            self.blocks[key][to] = np.where(better, np.where(kind == OPEN, 0, blocks[own]), self.blocks[key][to])
            self.kinds[key][to] = np.where(better, kind, known)

    def within(self, low: np.ndarray, size) -> tuple[np.ndarray, np.ndarray]:
        """The blocks of a box, and what is known of each."""
        blocks, kinds = np.zeros(size, np.uint16), np.zeros(size, np.uint8)
        first, last = np.floor_divide(low, BRICK), np.floor_divide(np.add(low, size) - 1, BRICK)
        for key in np.ndindex(*(last - first + 1)):
            key = tuple(int(v) for v in np.add(key, first))
            if key in self.blocks:
                at = np.array(key) * BRICK
                a, b = np.maximum(at, low), np.minimum(at + BRICK, np.add(low, size))
                to, of = (tuple(slice(*r) for r in zip(a - o, b - o)) for o in (low, at))
                blocks[to], kinds[to] = self.blocks[key][of], self.kinds[key][of]
        return blocks, kinds

    def back(self, low, high, outside) -> None:
        """
        Bungie's walls have nothing behind them. Here they are some blocks thick, so that a rocket leaves a hole in them
        and not a view of nothing, and beyond those is the :data:`END`.

        :param outside: which of some places are in no room of the level
        """
        low, high = np.asarray(low), np.asarray(high)
        steps = [(0, 0, 0), *map(tuple, masonry.STEP.tolist())]
        changed = set(self.blocks)
        for step in range(THICK + 1):
            near = {(x + a, y + b, z + c) for x, y, z in changed for a, b, c in steps}
            found = [self._behind(key, low, high) for key in near]
            found = [f for f in found if f is not None]
            if not found:
                return
            cells, blocks = (np.concatenate(v) for v in zip(*found))
            beyond = outside(cells + 0.5)
            kinds = np.where(beyond & (step < THICK), FILLER, HOLLOW)
            blocks = np.where(beyond, blocks if step < THICK else END, 0)
            order = np.lexsort((cells // BRICK).T)
            cells, blocks, kinds = cells[order], blocks[order], kinds[order]
            keys, first = np.unique(cells // BRICK, axis=0, return_index=True)
            changed = {tuple(k) for k in keys.tolist()}
            for key, a, b in zip(map(tuple, keys.tolist()), first, self._ends(first, len(cells))):
                if key not in self.blocks:
                    self.blocks[key], self.kinds[key] = np.zeros((BRICK,) * 3, np.uint16), np.zeros((BRICK,) * 3, np.uint8)
                at = tuple((cells[a:b] - np.multiply(key, BRICK)).T)
                self.blocks[key][at], self.kinds[key][at] = blocks[a:b], kinds[a:b]

    def _behind(self, key, low, high):
        """The places of a brick of which nothing is known, beside a block; and what it is made of."""
        at = np.multiply(key, BRICK)
        if (at + BRICK <= low).any() or (at >= high).any():
            return None
        if key in self.kinds and (self.kinds[key] > 0).all():
            return None
        blocks, kinds = self.within(at - 1, (BRICK + 2,) * 3)
        of = np.zeros((BRICK,) * 3, np.uint16)
        for x, y, z in masonry.STEP:
            beside = blocks[1 + x:BRICK + 1 + x, 1 + y:BRICK + 1 + y, 1 + z:BRICK + 1 + z]
            of = np.where((of == 0) & (beside != END), beside, of)
        cells = np.argwhere((kinds[1:-1, 1:-1, 1:-1] == 0) & (of > 0))
        inside = ((cells + at >= low) & (cells + at < high)).all(1)
        cells = cells[inside]
        if not len(cells):
            return None
        kind = (of[tuple(cells.T)].astype(np.int64) - 1) // masonry.FORMS
        return cells + at, 1 + kind * masonry.FORMS + forms.FULL

    def shown(self, plain: np.ndarray, low, high) -> np.ndarray:
        """Those of some faces that somebody may get to see: not what lies against a whole block or the end."""
        out = []
        order = np.lexsort((plain[:, :3] // BRICK).T)
        plain = plain[order]
        keys, first = np.unique(plain[:, :3] // BRICK, axis=0, return_index=True)
        for key, a, b in zip(keys, first, self._ends(first, len(plain))):
            some = plain[a:b]
            at = key * BRICK
            blocks, _ = self.within(at - 1, (BRICK + 2,) * 3)
            cells = some[:, :3] - at + 1
            form = (blocks[tuple(cells.T)].astype(int) - 1) % masonry.FORMS
            side = masonry.SIDE[form, some[:, 3]]
            step = np.where(side[:, None] >= 0, masonry.STEP[side], 0)
            beside = blocks[tuple((cells + step).T)].astype(int)
            there = some[:, :3] + step
            shut = (beside == END) | (beside > 0) & ((beside - 1) % masonry.FORMS == forms.FULL) | ((there < low) | (there >= high)).any(1)
            out.append(some[(side < 0) | ~shut])
        return np.concatenate(out) if out else plain

    @staticmethod
    def _ends(first: np.ndarray, count: int) -> np.ndarray:
        """Where each run of equal keys ends, whatever order the runs are in."""
        starts = np.append(np.sort(first), count)
        return starts[np.searchsorted(starts, first, "right")]

    def bare(self, low: np.ndarray, blocks: np.ndarray, kinds: np.ndarray) -> np.ndarray:
        """
        Faces one part took for covered and did not paint, which lie open now that others have had their say.

        :return: x, y, z and the number of the face, as :func:`written` wants them
        """
        there, known = self.within(np.asarray(low) - 1, np.add(blocks.shape, 2))
        mine = np.pad(kinds, 1)
        cells = np.argwhere((blocks > 0) & (there[1:-1, 1:-1, 1:-1] == blocks))
        form = (blocks[tuple(cells.T)].astype(int) - 1) % masonry.FORMS
        out = []
        for j in range(masonry.NUMBER.max()):
            side = np.where(masonry.NUMBER[form] > j, masonry.SIDE[form, j], -1)
            c, s = cells[side >= 0], side[side >= 0]
            beside = tuple((c + 1 + masonry.STEP[s]).T)
            on = (known[beside] == OPEN) & (mine[beside] >= FILLER)
            out.append(np.column_stack([c[on] + low, np.full(on.sum(), j)]))
        return np.concatenate(out)

    def written(self) -> tuple[int, bytes]:
        """How many columns there are, and those."""
        columns: dict[tuple[int, int], list[tuple[int, np.ndarray]]] = {}
        for x, y, z in sorted(self.blocks):
            some = self.blocks[x, y, z].transpose(1, 2, 0)  # x fastest, then z, then y
            if some.any():
                columns.setdefault((x, z), []).append((y, some))
        rows, body = [], []
        at = 0
        for (x, z), bricks in columns.items():
            whole, head = [], [struct.pack("<H", len(bricks))]
            for y, some in bricks:
                same = bool((some == some[0, 0, 0]).all())
                head.append(struct.pack("<hH", y, int(some[0, 0, 0]) if same else OWN))
                if not same:
                    whole.append(some.astype("<u2").tobytes())
            data = zlib.compress(b"".join(head + whole), 9)
            rows.append(struct.pack("<hhII", x, z, at, len(data)))
            body.append(data)
            at += len(data)
        return len(rows), b"".join(rows + body)


def written(corners: np.ndarray, kinds: np.ndarray, flags: np.ndarray, names: list[str], bricks: Bricks, plain: np.ndarray, low, high) -> bytes:
    """
    :param corners: three for each face
    :param kinds: what each face is made of, one of ``names``
    :param plain: x, y, z and the number of a face for each that nobody painted
    """
    count, blocks = bricks.written()
    header = {"triangles": len(corners) // 3, "materials": names, "low": [int(v) for v in low], "size": [int(v) for v in np.subtract(high, low)],
              "shapes": masonry.FORMS, "blocks": [r["name"] for r in masonry.Blocks().rows], "plain": len(plain), "columns": count}
    text = json.dumps(header, separators=(",", ":")).encode()
    text += b" " * (-len(text) % 4)
    return b"HGN2" + struct.pack("<I", len(text)) + text + corners.astype("<f4").tobytes() + kinds.astype(np.uint8).tobytes() \
        + flags.astype(np.uint8).tobytes() + plain[:, :3].astype("<i2").tobytes() + plain[:, 3].astype(np.uint8).tobytes() + blocks
