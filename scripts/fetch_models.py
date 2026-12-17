"""Fetch the speech models and libraries the app packs, at pinned versions with SHA-256 checks.

    python scripts/fetch_models.py

Writes (all git-ignored):
- android/app/src/main/assets/vosk-hi/      Vosk small Hindi 0.22, plus a `uuid` file for StorageService.unpack
- android/app/src/main/assets/silero_vad.onnx
- android/app/libs/sherpa-onnx-2.0.4.aar
- models/vosk-hi-words.txt                   the model's word list, read from the symbol table in graph/Gr.fst
                                              (the model ships no words.txt); the vocabulary test reads it
Downloads are cached in models/.
"""
import hashlib
import io
import shutil
import struct
import sys
import urllib.request
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
CACHE = ROOT / "models"
APP = ROOT / "android" / "app"

FILES = {
    "vosk-model-small-hi-0.22.zip": (
        "https://alphacephei.com/vosk/models/vosk-model-small-hi-0.22.zip",
        "7c50a10866889f0ac21d912c20537a055a597ed09fc1d3e5bcd798f9f0017e48",
    ),
    "sherpa-onnx-2.0.4.aar": (
        "https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.4/sherpa-onnx-2.0.4.aar",
        "1a0408dd0b315e20c2f7a340476c56e5581e923f44e0dc38e9f7750640905efc",
    ),
    "silero_vad.onnx": (
        "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/silero_vad.onnx",
        "9e2449e1087496d8d4caba907f23e0bd3f78d91fa552479bb9c23ac09cbb1fd6",
    ),
}


def sha256(p: Path) -> str:
    h = hashlib.sha256()
    with p.open("rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def fetch(name: str) -> Path:
    url, want = FILES[name]
    CACHE.mkdir(exist_ok=True)
    p = CACHE / name
    if not p.exists() or sha256(p) != want:
        print(f"downloading {url}")
        tmp = p.with_suffix(p.suffix + ".part")
        with urllib.request.urlopen(url) as r, tmp.open("wb") as f:
            shutil.copyfileobj(r, f)
        tmp.replace(p)
    got = sha256(p)
    if got != want:
        sys.exit(f"SHA-256 mismatch for {name}: {got}")
    return p


def read_symbols(fst: Path) -> list[str]:
    """Input symbols of an OpenFst binary file (header, then the symbol table when flags & 1)."""
    b = fst.read_bytes()
    o = 0

    def i32():
        nonlocal o
        v = struct.unpack_from("<i", b, o)[0]
        o += 4
        return v

    def i64():
        nonlocal o
        v = struct.unpack_from("<q", b, o)[0]
        o += 8
        return v

    def s():
        nonlocal o
        n = i32()
        v = b[o:o + n].decode("utf-8")
        o += n
        return v

    if i32() != 2125659606:
        sys.exit("not an OpenFst file")
    s(); s()                     # fst type, arc type
    i32()                        # version
    flags = i32()
    i64(); i64(); i64(); i64()   # properties, start, states, arcs
    if not flags & 1:
        sys.exit("Gr.fst has no symbol table")
    if i32() != 2125658996:
        sys.exit("bad symbol table magic")
    s()                          # table name
    i64()                        # available key
    n = i64()
    words = []
    for _ in range(n):
        words.append(s())
        i64()
    return words


def main():
    z = fetch("vosk-model-small-hi-0.22.zip")
    dest = APP / "src" / "main" / "assets" / "vosk-hi"
    if dest.exists():
        shutil.rmtree(dest)
    with zipfile.ZipFile(z) as zf:
        prefix = "vosk-model-small-hi-0.22/"
        for info in zf.infolist():
            if info.is_dir() or not info.filename.startswith(prefix):
                continue
            rel = info.filename[len(prefix):]
            if rel == "README":
                continue
            out = dest / rel
            out.parent.mkdir(parents=True, exist_ok=True)
            out.write_bytes(zf.read(info))
    (dest / "uuid").write_text(FILES["vosk-model-small-hi-0.22.zip"][1][:16] + "\n")
    words = read_symbols(dest / "graph" / "Gr.fst")
    (CACHE / "vosk-hi-words.txt").write_text("\n".join(words) + "\n", encoding="utf-8")
    print(f"vosk-hi: {len(words)} words")

    libs = APP / "libs"
    libs.mkdir(exist_ok=True)
    shutil.copy2(fetch("sherpa-onnx-2.0.4.aar"), libs / "sherpa-onnx-2.0.4.aar")
    shutil.copy2(fetch("silero_vad.onnx"), APP / "src" / "main" / "assets" / "silero_vad.onnx")
    print("done")


if __name__ == "__main__":
    main()
