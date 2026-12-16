#!/usr/bin/env python3
"""Check the same release ZIP against every supported Windows Rider branch, offline."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess
import sys
from tempfile import mkdtemp
import xml.etree.ElementTree as ET

from build import check_distribution
from project import BUILD, DISTRIBUTION, PLUGIN_ID, PLUGIN_XML, ROOT, VERSION, find_rider

CACHE = BUILD / "compat"
BRANCHES = {"2024.3": 243, "2025.1": 251, "2025.2": 252, "2025.3": 253,
            "2026.1": 261, "2026.2": 262, "2026.3": 263}


def run(log, command):
    with log.open("wb") as output:
        status = subprocess.run(command, cwd=ROOT, stdout=output, stderr=subprocess.STDOUT).returncode
    if status:
        raise SystemExit(f"Failed with exit code {status}. See {log}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--sdks", type=Path, default=CACHE, help="folder with RD-2024.3, RD-2025.1, ...")
    parser.add_argument("--extra", type=Path, action="append", default=[], help="additional Rider installation")
    parser.add_argument("--verifier", type=Path, default=CACHE / "verifier.jar")
    parser.add_argument("--ui", action="store_true", help="launch each IDE for English and Chinese self-tests")
    options = parser.parse_args()
    if not options.verifier.is_file():
        parser.error(f"Missing Plugin Verifier CLI: {options.verifier}")
    bounds = ET.parse(PLUGIN_XML).find("idea-version")
    if (bounds.get("since-build"), bounds.get("until-build")) != (
            str(min(BRANCHES.values())), f"{max(BRANCHES.values())}.*"):
        parser.error("Synchronize the Rider test matrix with plugin.xml")
    ides = {}
    for version, branch in BRANCHES.items():
        ide = find_rider(options.sdks / ("RD-" + version))
        ides[ide] = branch
    for path in options.extra:
        ides.setdefault(find_rider(path), None)
    check_distribution(DISTRIBUTION)
    digest = hashlib.sha256(DISTRIBUTION.read_bytes()).hexdigest()
    CACHE.mkdir(parents=True, exist_ok=True)
    out = Path(mkdtemp(prefix="verification-", dir=CACHE))
    print(f"Reports: {out}", flush=True)
    java = find_rider(options.sdks / ("RD-" + max(BRANCHES))) / "jbr/bin/java.exe"
    results = {}
    python = [sys.executable, "-X", "utf8"]
    for ide, branch in ides.items():
        build = (ide / "build.txt").read_text(encoding="utf-8").strip()
        match = re.fullmatch(r"RD-(\d+)(?:\.\d+)+", build)
        if not match or int(match[1]) not in BRANCHES.values() or (branch and int(match[1]) != branch):
            parser.error(f"Unexpected Rider build {build} in {ide}")
        if build in results:
            continue
        print(f"Checking {build}", flush=True)
        folder = out / build
        folder.mkdir()
        run(folder / "eps.log", [*python, "tools/eps.py", ide])
        reports = folder / "reports"
        run(folder / "verifier.log", [java, "-Xmx4g", f"-Dplugin.verifier.home.dir={CACHE / 'home'}",
            f"-Djava.io.tmpdir={folder}", "-Duser.language=en", "-Dfile.encoding=UTF-8",
            "-jar", options.verifier.resolve(), "check-plugin", DISTRIBUTION, ide, "-offline",
            "-verification-reports-dir", reports, "-runtime-dir", ide / "jbr"])
        verdict = reports / build / "plugins" / PLUGIN_ID / VERSION / "verification-verdict.txt"
        if not verdict.is_file() or verdict.read_text(encoding="utf-8").strip() != "Compatible":
            raise SystemExit(f"No passing Plugin Verifier verdict for {build}. See {folder}")
        checks = ["extensions", "Compatible"]
        if options.ui:
            for locale in ("en", "zh-CN"):
                run(folder / f"{locale}.log", [*python, "tools/smoke.py", ide, "--versioned-sandbox",
                                                "--selftest", "--locale=" + locale])
                checks.append(locale)
        if hashlib.sha256(DISTRIBUTION.read_bytes()).hexdigest() != digest:
            raise SystemExit("The distribution changed during verification")
        results[build] = checks
        (out / "results.json").write_text(json.dumps(
            {"file": DISTRIBUTION.name, "sha256": digest, "results": results}, indent=2), encoding="utf-8")
    print(f"COMPATIBILITY OK ({len(results)} builds, SHA-256 {digest})")


if __name__ == "__main__":
    main()
