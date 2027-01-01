"""Read-only checks for the batch 8 pre-upgrade layout. Python 3.11+, no launcher."""
import argparse
import hashlib
import json
from pathlib import Path
import subprocess
import zipfile

base = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser()
parser.add_argument("candidate", type=Path)
parser.add_argument("--pack", type=Path, default=base.parent.parent / "play/gtnh-runtime/terminal-import-8767")
args = parser.parse_args()
if not __debug__:
    raise RuntimeError("Run without -O")
pack = args.pack.resolve()
world = pack / "GTIdleTrial"
old = pack / "mods/gtnh-web-terminal.jar"
test = "71f5f4b4-652a-388b-9341-81bd888349a4"
candidate = args.candidate.resolve(strict=True)
assert not candidate.is_relative_to(pack)
files = [old, candidate, pack / "config/gtnhwebterminal.cfg", pack / "server.properties",
         world / "data/gtnhwebterminal_plots.dat", world / "level.dat",
         world / "betterquesting/QuestDatabase.json", world / "serverutilities/universe.dat",
         world / "playerdata" / (test + ".dat"),
         world / "betterquesting/QuestProgress" / (test + ".json")]

def digest(path):
    with path.open("rb") as f:
        return hashlib.file_digest(f, "sha256").hexdigest().upper()

before = {p: digest(p) for p in files}
print("installed", before[old], "candidate", before[candidate], flush=True)
try:
    with zipfile.ZipFile(old) as previous, zipfile.ZipFile(candidate) as jar:
        assert jar.testzip() is None
        prefix = "dev/liooil/gtnhwebterminal/"
        removed = set(previous.namelist()) - set(jar.namelist())
        retired = {prefix + "GuidePreferences.class", "assets/gtnhwebterminal/web/guide.js"}
        assert removed == {prefix + "PlatformGuard.class"} | retired.intersection(previous.namelist()), removed
        assert retired.isdisjoint(jar.namelist())
        classes = [p for p in jar.namelist() if p.endswith(".class")]
        for name in classes:
            raw = jar.read(name)
            assert b"PlatformGuard" not in raw and b"resetUpdateEntityTick" not in raw
            assert int.from_bytes(raw[6:8], "big") <= 52
        for name in ["MiningRegion", "MiningStore", "MiningGenerator"]:
            cls = prefix + name + ".class"
            assert previous.read(cls) == jar.read(cls)
        for name in ["PlotClaims", "NativeClaims", "WorkshopTickets", "QuestEngine",
                     "Battle", "Ranch", "Garden", "Expedition", "CraftCenter"]:
            assert prefix + name + ".class" in classes
        folder = "assets/gtnhwebterminal/web/"
        web = [p for p in jar.namelist() if p.startswith(folder) and not p.endswith("/")]
        assert set(web) == {folder + p.name for p in (base / "src/main/resources" / folder).iterdir() if p.is_file()}
        for name in web:
            assert jar.read(name) == (base / "src/main/resources" / name).read_bytes(), name
        for item in [previous, jar]:
            print(item.filename, "version", json.loads(item.read("mcmod.info"))["modList"][0]["version"])
        print("PASS jar CRC, classes", len(classes), "web", len(web))
    copies = []
    for path in (pack / "mods").rglob("*.jar"):
        with zipfile.ZipFile(path) as item:
            if prefix + "GtnhWebTerminal.class" in item.namelist():
                copies.append(path.name)
    print("Terminal jars on disk", copies, "REVIEW DUPLICATES" if len(copies) != 1 else "")
    tickets = list(world.rglob("forcedchunks.dat"))
    empty = bytes([10,0,0,9,0,10]) + b"TicketList" + bytes(6)
    assert tickets and all(p.read_bytes() == empty for p in tickets)
    mines = world / "gtnhwebterminal-mines"
    assert not list(mines.rglob("*.pending"))
    records = [json.loads(p.read_bytes()) for p in mines.glob("*/*.json")]
    assert all(d["format"] == 1 and (d.get("removed") or d.get("shaft") is not None) for d in records)
    print("empty ticket lists", len(tickets), "mines", len(records), "removed", sum(bool(d.get("removed")) for d in records))
    for path in [world / "gtnhwebterminal-ranches", world / "gtnhwebterminal-battles"]:
        assert not path.exists(), "Recheck new state: " + path.name
    for script, flag, source in [("foundations-offline", "--migration", world), ("quest-offline", "--preflight", pack)]:
        subprocess.run(["node", str(base / "scripts" / (script + ".cjs")), flag, str(source)], cwd=base, check=True)
finally:
    changed = [p.name for p in files if before[p] != digest(p)]
    assert not changed, "Source changed during audit; repeat on stable inputs: " + str(changed)
    print("PASS monitored file digests unchanged", len(files))
