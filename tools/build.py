#!/usr/bin/env python3
"""Build the Marketplace ZIP with the installed Rider JBR, without Gradle or network access."""
import argparse
from io import BytesIO
from pathlib import Path
import shutil
from tempfile import TemporaryDirectory
from zipfile import ZIP_DEFLATED, ZipFile

from project import (BASELINE, DISTRIBUTION, JAR_NAME, MAIN, OFFLINE, PACKAGE, PACKAGE_PATH, PLUGIN_XML,
                     RESOURCES, ROOT, TEST_JAVA, classpath, compile_java, find_rider, ide_jars, run_jbr)

LICENSE = ROOT / "LICENSE"


def verify(rider, jars, classes):
    checks = classes.parent / "verify"
    compile_java(rider, [TEST_JAVA / "Verify.java"], checks, jars)
    run_jbr(rider, "java", classes.parent, [
        "-cp", classpath([checks, classes, *jars]), PACKAGE + ".Verify",
        "--plugin-xml", (classes / "META-INF/plugin.xml").as_posix(),
        "--classes", classes.as_posix(), "--rider", rider.as_posix(),
    ])


def package(classes, candidate):
    # Do not walk build/dist or other output directories. Only this build's files belong in the ZIP.
    jar = BytesIO()
    with ZipFile(jar, "w", ZIP_DEFLATED) as archive:
        for file in sorted(classes.rglob("*")):
            if file.is_file():
                archive.write(file, file.relative_to(classes).as_posix())
    with ZipFile(candidate, "w", ZIP_DEFLATED) as archive:
        archive.writestr(JAR_NAME, jar.getvalue())


def check_distribution(path):
    with ZipFile(path) as archive:
        if archive.namelist() != [JAR_NAME]:
            raise SystemExit(f"Unexpected ZIP layout: {archive.namelist()}")
        data = archive.read(JAR_NAME)
    with ZipFile(BytesIO(data)) as jar:
        names = set(jar.namelist())
        required = {"assist/game_assist.py", "META-INF/plugin.xml", "META-INF/ue-unreal-link.xml", "META-INF/pluginIcon.svg", "META-INF/pluginIcon_dark.svg",
                    "messages/UEToolkitBundle.properties", "messages/UEToolkitBundle_zh.properties",
                    "support/alipay.png", "support/wechat.png", "META-INF/LICENSE",
                    PACKAGE_PATH.as_posix() + "/UEBuildProgressService.class"}
        if missing := required - names:
            raise SystemExit(f"Missing plugin entries: {sorted(missing)}")
        if jar.read("META-INF/plugin.xml") != PLUGIN_XML.read_bytes():
            raise SystemExit("Packaged descriptor differs from source")
        if jar.read("META-INF/LICENSE") != LICENSE.read_bytes():
            raise SystemExit("Packaged license differs from source")
        for name in names:
            if name.startswith((PACKAGE_PATH.as_posix() + "/", "com/uecpp/toolkit/")) and name.endswith(".class"):
                if not any(tag in name for tag in ("SelfTest", "ReplayTest", "TailerTest", "ToolkitTest", "/Verify")):
                    if int.from_bytes(jar.read(name)[6:8], "big") != 65:
                        raise SystemExit(f"Expected Java 21 bytecode: {name}")
                    continue
            elif name in required or (name.startswith("icons/") and name.endswith(".svg")):
                continue
            raise SystemExit(f"Unexpected plugin entry: {name}")
        if bad := jar.testzip():
            raise SystemExit(f"Invalid JAR entry: {bad}")
        print(f"PACKAGE OK ({len(names)} JAR entries)")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--rider", help="Rider installation directory")
    parser.add_argument("--skip-verify", action="store_true", help="skip Rider API checks")
    options = parser.parse_args()
    rider = find_rider(options.rider or (BASELINE if BASELINE.is_dir() else None))
    build = (rider / "build.txt").read_text(encoding="utf-8").strip()
    if not build.startswith("RD-243."):
        print("Development SDK only. Use Rider 2024.3 and tools/compat.py for release verification.")
    jars = ide_jars(rider)
    print(f"Rider: {rider} ({len(jars)} jars)", flush=True)
    OFFLINE.mkdir(parents=True, exist_ok=True)
    with TemporaryDirectory(dir=OFFLINE) as work:
        classes = Path(work) / "main"
        compile_java(rider, (MAIN / "java").rglob("*.java"), classes, jars)
        shutil.copytree(RESOURCES, classes, dirs_exist_ok=True)
        shutil.copyfile(LICENSE, classes / "META-INF/LICENSE")
        if not options.skip_verify:
            verify(rider, jars, classes)
        candidate = Path(work) / DISTRIBUTION.name
        package(classes, candidate)
        check_distribution(candidate)
        DISTRIBUTION.parent.mkdir(exist_ok=True)
        candidate.replace(DISTRIBUTION)
    print(f"ZIP: {DISTRIBUTION} ({DISTRIBUTION.stat().st_size} bytes)")


if __name__ == "__main__":
    main()
