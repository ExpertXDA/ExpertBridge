"""Package frozen animation builds and only evidence recorded against those exact client JARs."""
from pathlib import Path
import hashlib
import json
import os
import re
import shutil
import xml.etree.ElementTree as ET
import zipfile

ROOT = Path(__file__).resolve().parents[1]
VERSION = re.search(r"version\s*=\s*'([^']+)'", (ROOT / "build.gradle").read_text())[1]
OUT = ROOT / "dist" / f"ExpertBridge-{VERSION}"
REPORT = ROOT / "evidence" / f"animation-compat-{VERSION}"
OUT.mkdir(parents=True, exist_ok=True)
REPORT.mkdir(parents=True, exist_ok=True)


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def save(path, value):
    path.write_text(json.dumps(value, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


jars = []
for module, prefix, suffix in (
        ("api", "expertbridge-api", ""), ("core", "expertbridge-core", ""),
        ("paper", "expertbridge-paper", ""), ("velocity", "expertbridge-velocity", ""),
        ("fabric", "expertbridge", "-fabric"), ("forge", "expertbridge", "-forge"),
        ("neoforge", "expertbridge", "-neoforge")):
    source = ROOT / module / "build/libs" / f"{prefix}-{VERSION}{suffix}.jar"
    with zipfile.ZipFile(source) as z:
        assert z.testzip() is None
        assert len(z.namelist()) == len(set(z.namelist()))
        assert not any("/lab/" in n or "/animationlab/" in n for n in z.namelist())
        assert not any(n.startswith(("com/tom/cpm/", "traben/entity_model_features/")) for n in z.namelist())
    shutil.copy2(source, OUT / source.name)
    jars.append({"module": module, "file": source.name, "sha256": digest(source)})
hashes = {jar["module"]: jar["sha256"] for jar in jars}

runs = []
for path in sorted((ROOT / "evidence/animation-1.3").glob("*/result.json")):
    result = json.loads(path.read_text())
    if (result.get("version") == VERSION and result.get("status") == "CAPTURED"
            and result.get("pinned_client_sha256") == hashes.get(result.get("loader"))):
        runs.append({"path": path.relative_to(ROOT).as_posix(), "result": result})
loaders = {"fabric", "forge", "neoforge"}
assert {r["result"]["loader"] for r in runs if r["result"].get("custom_model", {}).get("renderer") == "cpm"} == loaders
assert {r["result"]["loader"] for r in runs if r["result"].get("custom_model", {}).get("renderer") == "emf"} == loaders
assert {r["result"]["loader"] for r in runs if r["result"].get("combat_animation", {}).get("status") == "PASS" and "custom_model" not in r["result"]} == loaders
assert {r["result"]["loader"] for r in runs if r["result"].get("compatibility", {}).get("status") == "PASS"} >= {"fabric", "neoforge"}
assert any("expertbridge-paper-1.3.0-dev.10.jar" in r["result"]["jars"] for r in runs)
tests = []
for module in ("core", "fabric"):
    target = REPORT / f"{module}-tests"
    target.mkdir(exist_ok=True)
    for path in (ROOT / "evidence/tests" / module).rglob("TEST-*.xml"):
        result = ET.parse(path).getroot()
        assert int(result.get("failures", 0)) == 0 and int(result.get("errors", 0)) == 0
        tests.append({"module": module, "suite": result.get("name"), "tests": int(result.get("tests", 0))})
        shutil.copy2(path, target / path.name)
save(REPORT / "artifacts.json", jars)
save(REPORT / "acceptance.json", {
    "status": "PASS_SELECTED_MATRIX", "version": VERSION, "production_deployed": False,
    "tests": sum(t["tests"] for t in tests), "suites": tests,
    "runtime_runs": [{"path": r["path"], "loader": r["result"]["loader"],
                      "combat": r["result"].get("combat_animation"),
                      "custom_model": r["result"].get("custom_model"),
                      "compatibility": r["result"].get("compatibility"),
                      "extended": r["result"].get("extended", False)} for r in runs],
    "not_run": ["Patched mod in the user's live server session", "Linux/macOS",
                "Every CPM/EMF pack, accessory, armor, item or first-person override",
                "CPM and a CEM pack replacing the same player model simultaneously"],
    "full_original_spec_complete": False})
(OUT / "SHA256SUMS.txt").write_text("".join(f'{j["sha256"]}  {j["file"]}\n' for j in jars))


def archive(path, entries):
    with zipfile.ZipFile(path, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=6) as z:
        for file, name in sorted(entries, key=lambda item: item[1]):
            info = zipfile.ZipInfo(name, date_time=(2026, 11, 5, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            info.external_attr = 0o100644 << 16
            z.writestr(info, file.read_bytes())
    with zipfile.ZipFile(path) as z:
        assert z.testzip() is None


sources = []
excluded = {"build", ".gradle", ".git", "run", "dist", "evidence", "__pycache__", "node_modules", ".idea"}
for parent, directories, files in os.walk(ROOT):
    directories[:] = [d for d in directories if d not in excluded]
    for name in files:
        path = Path(parent) / name
        if path.suffix in {".log", ".jfr", ".hprof", ".zip"}:
            continue
        if path.suffix == ".jar" and name != "gradle-wrapper.jar":
            continue
        sources.append((path, path.relative_to(ROOT).as_posix()))
archive(OUT / f"ExpertBridge-{VERSION}-sources.zip", sources)
entries = [(OUT / j["file"], "dist/" + j["file"]) for j in jars]
entries += [(OUT / "SHA256SUMS.txt", "SHA256SUMS.txt")]
for path in [ROOT / "README.md", ROOT / "KNOWN_ISSUES.md", *(ROOT / "docs").glob("*.md"), *REPORT.rglob("*")]:
    if path.is_file():
        entries.append((path, path.relative_to(ROOT).as_posix()))
for run in runs:
    folder = (ROOT / run["path"]).parent
    entries.extend((p, p.relative_to(ROOT).as_posix()) for p in folder.iterdir() if p.is_file())
archive(OUT / f"ExpertBridge-{VERSION}.zip", entries)
(OUT / "ARCHIVE-SHA256SUMS.txt").write_text("".join(
    f"{digest(p)}  {p.name}\n" for p in sorted(OUT.glob("*.zip"))))
print(json.dumps({"version": VERSION, "runtime_runs": len(runs), "tests": sum(t["tests"] for t in tests),
                  "jars": len(jars), "source_files": len(sources), "output": str(OUT)}, ensure_ascii=False))
