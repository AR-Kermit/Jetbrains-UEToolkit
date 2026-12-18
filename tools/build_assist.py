"""Build the standalone Game Assist client with a JDK 21+ and no Rider SDK."""
from pathlib import Path
import argparse
import os
import shutil
import subprocess
import xml.etree.ElementTree as ET
from tempfile import TemporaryDirectory
from zipfile import ZipFile, ZIP_DEFLATED

ROOT = Path(__file__).resolve().parents[1]
MAIN = ROOT / "src/main"
PACKAGE = MAIN / "java/com/uecpp"
DEST = ROOT / "build/distributions/UE-Game-Assist.jar"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("jdk", nargs="?", default=os.environ.get("JAVA_HOME"))
    parser.add_argument("--portable", action="store_true", help="Bundle a Windows Java runtime via jpackage")
    args = parser.parse_args()
    home = args.jdk
    javac = Path(home) / "bin/javac" if home else shutil.which("javac")
    if not javac:
        raise SystemExit("Set JAVA_HOME or pass a JDK 21+ directory")
    sources = [ROOT / "tools/standalone/GameAssistDesktop.java", PACKAGE / "buildprogress/core/JsonLine.java",
               *sorted((PACKAGE / "toolkit/assist").glob("*.java"))]
    DEST.parent.mkdir(exist_ok=True, parents=True)
    with TemporaryDirectory(dir=ROOT / "build") as temp:
        classes = Path(temp) / "classes"
        subprocess.run([javac, "--release", "21", "-encoding", "UTF-8", "-d", classes, *sources], check=True)
        jar = Path(temp) / DEST.name
        with ZipFile(jar, "w", ZIP_DEFLATED) as archive:
            archive.writestr("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\r\n"
                             "Main-Class: com.uecpp.toolkit.assist.GameAssistDesktop\r\n\r\n")
            for file in sorted(classes.rglob("*.class")):
                archive.write(file, file.relative_to(classes).as_posix())
            for res in ["assist/game_assist.py", "messages/UEToolkitBundle.properties",
                        "messages/UEToolkitBundle_zh.properties"]:
                archive.write(MAIN / "resources" / res, res)
            archive.write(ROOT / "LICENSE", "META-INF/LICENSE")
        jar.replace(DEST)
        if args.portable:
            if os.name != "nt" or not home:
                raise SystemExit("Windows and a full JDK path are required for --portable")
            bundle = Path(temp) / "bundle"
            bundle.mkdir()
            inputs = Path(temp) / "input"
            inputs.mkdir()
            shutil.copyfile(DEST, inputs / DEST.name)
            subprocess.run([Path(home) / "bin/jpackage.exe", "--type", "app-image", "--name", "UE-Game-Assist",
                            "--app-version", ET.parse(MAIN / "resources/META-INF/plugin.xml").findtext("version"),
                            "--input", inputs, "--main-jar", DEST.name, "--dest", bundle,
                            "--add-modules", "java.desktop,jdk.charsets,jdk.localedata",
                            "--main-class", "com.uecpp.toolkit.assist.GameAssistDesktop"], check=True)
            app = bundle / "UE-Game-Assist"
            shutil.copyfile(ROOT / "LICENSE", app / "LICENSE.txt")
            shutil.copyfile(ROOT / "docs/GAME_ASSIST.md", app / "README.md")
            package = DEST.with_name("UE-Game-Assist-Windows.zip")
            shutil.make_archive(str(Path(temp) / package.stem), "zip", bundle)
            (Path(temp) / package.name).replace(package)
            print("Windows:", package)
    print("JAR:", DEST)


if __name__ == "__main__":
    main()
