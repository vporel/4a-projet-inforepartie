#!/usr/bin/env python3
"""Recopie templates/ et static/ vers le dossier de classes à chaque modification."""
import shutil
import time
from pathlib import Path

SRC_ROOT = Path("src/main/resources")
DST_ROOT = Path("target/classes")        # Gradle : Path("build/resources/main")
WATCHED = ["templates", "static"]
INTERVAL = 0.5                           # secondes entre deux scans


def snapshot() -> dict[Path, int]:
    state = {}
    for folder in WATCHED:
        base = SRC_ROOT / folder
        if base.exists():
            for f in base.rglob("*"):
                if f.is_file():
                    state[f] = f.stat().st_mtime_ns
    return state


def dest(f: Path) -> Path:
    return DST_ROOT / f.relative_to(SRC_ROOT)


def copy(f: Path) -> None:
    d = dest(f)
    d.parent.mkdir(parents=True, exist_ok=True)
    shutil.copy2(f, d)
    print(f"copié     {f}")


def remove(f: Path) -> None:
    d = dest(f)
    if d.exists():
        d.unlink()
        print(f"supprimé  {d}")


def main() -> None:
    previous = snapshot()
    for f in previous:                    # synchronisation initiale
        copy(f)
    print(f"Surveillance de {SRC_ROOT} ({', '.join(WATCHED)})... Ctrl+C pour arrêter")

    try:
        while True:
            time.sleep(INTERVAL)
            current = snapshot()
            for f, mtime in current.items():
                if previous.get(f) != mtime:
                    copy(f)
            for f in previous.keys() - current.keys():
                remove(f)
            previous = current
    except KeyboardInterrupt:
        print("\nArrêt.")


if __name__ == "__main__":
    main()