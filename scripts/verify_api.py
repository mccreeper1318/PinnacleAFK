"""Validate the API-only archive and the two sides of the Paper class-loader boundary."""

import hashlib
import sys
import zipfile
from pathlib import Path

API = "com/pinnaclesmp/pinnacleafk/api/v1/"
TYPES = {
    "AfkCause", "AfkDisplayRegistration", "AfkDisplayRenderer", "AfkDisplayToken",
    "AfkReleaseReason", "AfkSession", "AfkSnapshot", "AfkSurface", "ApiVersion",
    "PinnacleAfkApi", "PlayerEnterAfkEvent", "PlayerLeaveAfkEvent",
}
CLASSES = {API + name + ".class" for name in TYPES}


def entries(archive):
    files = [name for name in archive.namelist() if not name.endswith("/")]
    if len(files) != len(set(files)):
        raise ValueError(f"Duplicate archive entries in {archive.filename}")
    return set(files)


def verify(api, plugin, consumer, pin):
    with zipfile.ZipFile(api) as public, zipfile.ZipFile(plugin) as runtime, zipfile.ZipFile(consumer) as probe:
        if entries(public) != CLASSES | {"META-INF/MANIFEST.MF"}:
            raise ValueError("Unexpected API contents or missing public types")
        provided = {name for name in entries(runtime) if name.startswith(API)}
        if provided != CLASSES or any(runtime.read(name) != public.read(name) for name in CLASSES):
            raise ValueError("Plugin must embed exactly the compiled API classes")
        if entries(probe) != {"META-INF/MANIFEST.MF", "plugin.yml", "fixture/AfkApiProbe.class"}:
            raise ValueError("Consumer must not bundle any dependencies")

    # A byte-level contract lock covers public signatures, enum constants and implementation.
    checksum = hashlib.sha256(api.read_bytes()).hexdigest()
    expected = f"{checksum}  {api.name}\n"
    if pin.read_text(encoding="utf-8") != expected:
        raise ValueError(f"API lock mismatch. Do not replace a published version. Built {expected}")
    api.with_suffix(".jar.sha256").write_text(expected, encoding="utf-8")
    print(f"Verified {expected.strip()}")


if __name__ == "__main__":
    verify(*(Path(arg) for arg in sys.argv[1:]))
