"""Paths and JBR invocation shared by the offline tools."""
import os
from pathlib import Path
import subprocess
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
MAIN = ROOT / "src/main"
TEST = ROOT / "src/test"
PACKAGE = "com.uecpp.buildprogress"
PACKAGE_PATH = Path(*PACKAGE.split("."))
TEST_JAVA = TEST / "java" / PACKAGE_PATH
FIXTURES = TEST / "resources/ubt"
RESOURCES = MAIN / "resources"
PLUGIN_XML = RESOURCES / "META-INF/plugin.xml"
PLUGIN = "UEToolkit"
_descriptor = ET.parse(PLUGIN_XML)
PLUGIN_ID = _descriptor.findtext("id").strip()
PLUGIN_NAME = _descriptor.findtext("name").strip()
VERSION = _descriptor.findtext("version").strip()
BUILD = ROOT / "build"
OFFLINE = BUILD / "offline"
BASELINE = BUILD / "compat/RD-2024.3"
SANDBOX = BUILD / "sandbox"
DISTRIBUTION = BUILD / "distributions" / f"{PLUGIN}-{VERSION}.zip"
JAR_NAME = f"{PLUGIN}/lib/{PLUGIN}.jar"


def find_rider(explicit=None):
    override = explicit or os.environ.get("RIDER_HOME")
    if override:
        candidates = [Path(override).expanduser()]
    else:
        candidates = [Path(os.environ.get("LOCALAPPDATA", Path.home() / "AppData/Local")) / "Programs/Rider",
                      Path(os.environ.get("ProgramFiles", r"C:\Program Files")) / "JetBrains/Rider"]
    for path in candidates:
        if (path / "build.txt").is_file() and (path / "jbr/bin/javac.exe").is_file():
            return path.resolve()
    raise SystemExit("Rider with JBR not found. Set RIDER_HOME to the Rider installation directory.")


def ide_jars(rider):
    jars = sorted(rider.glob("lib/*.jar")) + sorted(rider.glob("plugins/*/lib/*.jar"))
    if not jars:
        raise SystemExit(f"No Rider jars found in {rider}")
    return jars


def run_jbr(rider, tool, workspace, args):
    # Java's @files handle the IDE's large classpath. Quote paths including spaces.
    if tool == "java":
        args = ["-Djava.io.tmpdir=" + workspace.as_posix(), *args]
    argfile = workspace / (tool + ".args")
    argfile.write_text("".join(f'"{arg}"\n' for arg in args), encoding="utf-8")
    subprocess.run([rider / "jbr/bin" / (tool + ".exe"), "@" + str(argfile)], cwd=ROOT, check=True)


def classpath(paths):
    return os.pathsep.join(path.as_posix() for path in paths)


def compile_java(rider, sources, output, dependencies=()):
    output.mkdir(parents=True, exist_ok=True)
    args = ["--release", "21", "-encoding", "UTF-8", "-proc:none", "-d", output.as_posix()]
    if dependencies:
        args.extend(["-cp", classpath(dependencies)])
    args.extend(path.as_posix() for path in sorted(sources))
    run_jbr(rider, "javac", output.parent, args)
