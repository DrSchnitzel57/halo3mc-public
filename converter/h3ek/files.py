"""Writes files whole or not at all, so that a run that was stopped never leaves half a file behind."""
from __future__ import annotations

import io
import time
from pathlib import Path

import numpy as np


def put(target: Path, data: bytes | str) -> None:
    target.parent.mkdir(parents=True, exist_ok=True)
    part = target.with_name(target.name + ".part")
    part.write_bytes(data.encode("utf-8") if isinstance(data, str) else data)
    for wait in (0.1, 0.4, 1.5, 0):  # Windows holds on to a file for a moment while it looks for viruses
        try:
            part.replace(target)
            return
        except PermissionError:
            if not wait:
                raise
            time.sleep(wait)


def arrays(target: Path, **rows: np.ndarray | str) -> None:
    held = io.BytesIO()
    np.savez(held, **rows)
    put(target, held.getvalue())
