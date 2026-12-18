#!/usr/bin/env python3
"""Smoke test: start Rider with a throwaway config/system directory and the built plugin installed.

The IDE is started with an isolated configuration, so the user's own settings are untouched. The script
waits until the plugin list has been loaded, then checks the IDE log for plugin errors and shuts the
instance down again.
"""

import os
import re
import subprocess
import sys
import time

from contextlib import contextmanager
from io import BytesIO
from pathlib import Path
from tempfile import TemporaryDirectory
import xml.etree.ElementTree as ET
from zipfile import ZIP_DEFLATED, ZipFile

from fixtures import write_replays
from project import (DISTRIBUTION, FIXTURES, JAR_NAME, PACKAGE, PLUGIN_ID, PLUGIN_NAME, SANDBOX, TEST_JAVA, VERSION,
                     compile_java, find_rider, ide_jars)

ARGS = [value for value in sys.argv[1:] if not value.startswith("--")]
RIDER = find_rider(ARGS[0] if ARGS else None)
IDE_BUILD = (RIDER / "build.txt").read_text(encoding="utf-8").strip()
if not re.fullmatch(r"RD-\d+(?:\.\d+)+", IDE_BUILD):
    raise SystemExit(f"Expected a Rider distribution, found {IDE_BUILD!r}")
if "--versioned-sandbox" in sys.argv:
    SANDBOX = SANDBOX / IDE_BUILD

DIST = SANDBOX / "toolkit-plugins"
LOG = SANDBOX / "log/idea.log"
SAMPLE = FIXTURES / "ubt-build.jsonl"
LOCALE = next((arg.split("=", 1)[1] for arg in sys.argv[1:] if arg.startswith("--locale=")), None)
if LOCALE not in (None, "en", "zh-CN"):
    raise SystemExit("Use --locale=en or --locale=zh-CN")
SCREENSHOTS = SANDBOX / "screenshots" / (LOCALE or "")
SHOT = SCREENSHOTS / "panel.png"
WINDOW_SHOT = SCREENSHOTS / "toolwindow.png"
SETTINGS_SHOT = SCREENSHOTS / "settings.png"
FILTER_SHOT = SCREENSHOTS / "problems.png"


def install(rider, selftest):
    """Start with the actual distribution. Instrument only the sandbox copy for UI tests."""
    if not DISTRIBUTION.is_file():
        raise SystemExit("Run python tools/build.py first")
    target = DIST / JAR_NAME
    target.parent.mkdir(parents=True, exist_ok=True)
    with ZipFile(DISTRIBUTION) as release:
        data = release.read(JAR_NAME)
    if not selftest:
        target.write_bytes(data)
        return

    with TemporaryDirectory(dir=SANDBOX) as work:
        jar = Path(work) / target.name
        jar.write_bytes(data)
        classes = Path(work) / "test"
        compile_java(rider, [TEST_JAVA / "UEBuildSelfTest.java", TEST_JAVA.parent / "toolkit/EditorBridgeSelfTest.java"],
                     classes, [jar, *ide_jars(rider)])
        with ZipFile(BytesIO(data)) as source, ZipFile(target, "w", ZIP_DEFLATED) as sandbox:
            for name in source.namelist():
                content = source.read(name)
                if name == "META-INF/plugin.xml":
                    descriptor = ET.fromstring(content)
                    listeners = ET.SubElement(descriptor, "applicationListeners")
                    ET.SubElement(listeners, "listener", {
                        "class": PACKAGE + ".UEBuildSelfTest",
                        "topic": "com.intellij.ide.AppLifecycleListener",
                    })
                    content = ET.tostring(descriptor, encoding="utf-8")
                sandbox.writestr(name, content)
            for file in classes.rglob("*.class"):
                sandbox.write(file, file.relative_to(classes).as_posix())


SLN = """Microsoft Visual Studio Solution File, Format Version 12.00
# Visual Studio Version 17
VisualStudioVersion = 17.0.31903.59
MinimumVisualStudioVersion = 10.0.40219.1
Global
	GlobalSection(SolutionConfigurationPlatforms) = preSolution
		Development Editor|Win64 = Development Editor|Win64
		DebugGame Editor|Win64 = DebugGame Editor|Win64
		Development|Win64 = Development|Win64
		Shipping|Win64 = Shipping|Win64
	EndGlobalSection
	GlobalSection(SolutionProperties) = preSolution
		HideSolutionNode = FALSE
	EndGlobalSection
EndGlobal
"""


def prepare():
    SCREENSHOTS.mkdir(parents=True, exist_ok=True)
    for part in ("config", "system", "log", "tmp"):
        os.makedirs(os.path.join(SANDBOX, part), exist_ok=True)
    if os.path.exists(LOG):
        os.remove(LOG)



@contextmanager
def test_profile():
    """Avoid a stalled dotTrace settings migration in the isolated 243 backend."""
    if not IDE_BUILD.startswith("RD-243."):
        yield
        return
    disabled = SANDBOX / "config/disabled_plugins.txt"
    if disabled.resolve() != disabled:
        raise SystemExit("Expected an isolated sandbox plugin list")
    original = disabled.read_bytes() if disabled.exists() else None
    try:
        disabled.write_bytes((original or b"") + b"\ncom.jetbrains.dotTrace.dotMemory\n")
        yield
    finally:
        if original is None:
            disabled.unlink(missing_ok=True)
        else:
            disabled.write_bytes(original)


@contextmanager
def test_language():
    """Rider reads the selected UI locale from the test profile before loading plugins."""
    if not LOCALE:
        yield
        return
    config = SANDBOX / "config"
    early = config / "early-access-registry.txt"
    general = config / "options/ide.general.xml"
    originals = {}
    for path in (early, general):
        if path.resolve() != path:
            raise SystemExit("Expected local test configuration files")
        originals[path] = path.read_bytes() if path.exists() else None
    entries = (originals[early] or b"").decode("utf-8").splitlines()
    values = dict(zip(entries[::2], entries[1::2]))
    values["i18n.locale"] = LOCALE
    settings = ET.fromstring(originals[general] or b"<application/>")
    registry = settings.find("component[@name='Registry']")
    if registry is None:
        registry = ET.SubElement(settings, "component", name="Registry")
    for old in registry.findall("entry[@key='i18n.locale']"):
        registry.remove(old)
    ET.SubElement(registry, "entry", key="i18n.locale", value=LOCALE, source="USER")
    try:
        early.write_bytes("".join(f"{k}\n{v}\n" for k, v in values.items()).encode("utf-8"))
        general.write_bytes(ET.tostring(settings, encoding="utf-8"))
        yield
    finally:
        for path, data in originals.items():
            if data is None:
                path.unlink(missing_ok=True)
            else:
                path.write_bytes(data)


@contextmanager
def trusted_fixture():
    """Only trust our fresh, generated test directory inside Rider's isolated test profile."""
    sandbox = SANDBOX.resolve()
    options = SANDBOX / "config/options"
    if sandbox != SANDBOX or options.resolve() != sandbox / "config/options":
        raise SystemExit("Expected isolated sandbox directories, not linked paths")
    options.mkdir(parents=True, exist_ok=True)
    config = options / "trusted-paths.xml"
    if config.is_symlink():
        raise SystemExit("Unexpected link for sandbox trust settings")
    original = config.read_bytes() if config.exists() else None
    with TemporaryDirectory(prefix="ue-smoke-", dir=sandbox) as temporary:
        root = Path(temporary).resolve()
        if root.parent != sandbox:
            raise SystemExit("Unexpected test location")
        (root / "selftest.sln").write_text(SLN, encoding="utf-8")
        demo = demo_project(root)
        application = ET.Element("application")
        component = ET.SubElement(application, "component", name="Trusted.Paths.Settings")
        paths = ET.SubElement(ET.SubElement(component, "option", name="TRUSTED_PATHS"), "list")
        ET.SubElement(paths, "option", value=root.as_posix())
        try:
            config.write_bytes(ET.tostring(application, encoding="utf-8"))
            yield demo
        finally:
            if original is None:
                config.unlink(missing_ok=True)
            else:
                config.write_bytes(original)


def demo_project(directory):
    """Small, self-contained fixture. Never point the IDE test at an existing game."""
    root = Path(directory)
    descriptor = root / "SampleGame.uproject"
    descriptor.write_text("{}", encoding="utf-8")
    config = root / "Config"
    config.mkdir()
    (config / "DefaultEngine.ini").write_text("""[/Script/EngineSettings.GameMapsSettings]
EditorStartupMap=/Game/Maps/Harbor
GameDefaultMap=/Game/Maps/Harbor
GlobalDefaultGameMode=/Script/SampleGame.HarborGameMode

[/Script/Engine.RendererSettings]
r.DefaultFeature.AutoExposure=True
r.DefaultFeature.MotionBlur=False
r.DefaultFeature.Bloom=True
r.Shadow.Virtual.Enable=1
r.AntiAliasingMethod=4
r.ReflectionMethod=1
r.DynamicGlobalIlluminationMethod=1
r.GenerateMeshDistanceFields=True
r.SupportSkyAtmosphere=True
r.DefaultFeature.LensFlare=False

[/Script/Engine.PhysicsSettings]
bSubstepping=True
MaxSubsteps=6
MaxSubstepDeltaTime=0.016667
""", encoding="utf-8")
    (config / "DefaultGame.ini").write_text("""[/Script/EngineSettings.GeneralProjectSettings]
ProjectName=SampleGame
ProjectVersion=1.2.0
Description=Harbor demo
[/Script/UnrealEd.ProjectPackagingSettings]
+MapsToCook=(FilePath="/Game/Maps/Harbor")
+MapsToCook=(FilePath="/Game/Maps/Lighthouse")
bUseIoStore=True
""", encoding="utf-8")
    logs = root / "Saved/Logs"
    logs.mkdir(parents=True)
    messages = [
        "LogInit: Display: Initializing game engine",
        "LogStreaming: Display: Loading /Game/Maps/Harbor",
        "LogWorld: Bringing World /Game/Maps/Harbor up for play",
        "LogTemp: Display: Loading player profile",
        "LogInput: Display: Input mapping context active",
        "LogAudio: Display: Audio device initialized",
        "LogHarbor: Display: Startup sequence complete",
        "LogStreaming: Warning: Texture pool over budget by 12 MiB",
        "LogWorld: Display: Streaming level Lighthouse",
        "LogGameMode: Display: Player joined",
        "LogHarbor: Display: Restored 4 checkpoints",
        "LogTemp: Warning: No save slot selected, using default",
        "LogAudio: Display: Switched to outdoor ambience",
        "LogHarbor: Display: Time of day set to 06:30",
        "LogStreaming: Error: Could not find /Game/Props/Beacon/Materials/MI_LighthouseGlass "
        "referenced by /Game/Maps/Harbor/Lighting/BP_Lighthouse.PersistentLevel.Lamp. "
        "Check whether the asset was moved or renamed and fix the redirector before cooking the map.",
        "LogHarbor: Warning: Using fallback mesh for Beacon",
        "LogWorld: Display: Level streaming complete",
        "LogGameMode: Display: Match state changed to InProgress",
    ]
    (logs / "SampleGame.log").write_text("".join(
        f"[2026.09.09-10.21.{i:02d}:125][{i:3d}]{msg}\n" for i, msg in enumerate(messages)), encoding="utf-8")
    return descriptor


def start(rider, selftest, demo):
    launcher = os.path.join(rider, "bin", "rider64.exe")
    if not os.path.exists(launcher):
        raise SystemExit("rider64.exe not found at " + launcher)
    command = [
        launcher,
        "-Djava.io.tmpdir=" + (SANDBOX / "tmp").as_posix(),
        "-Didea.config.path=" + os.path.join(SANDBOX, "config").replace("\\", "/"),
        "-Didea.system.path=" + os.path.join(SANDBOX, "system").replace("\\", "/"),
        "-Didea.log.path=" + os.path.join(SANDBOX, "log").replace("\\", "/"),
        "-Didea.plugins.path=" + DIST.as_posix(),
        "-Didea.suppress.statistics.prompt=true",
        "-Didea.first.run=true",
        "-Didea.is.unit.test=false",
        "-Dide.plugins.snapshot.on.start=false",
    ]
    if IDE_BUILD.startswith("RD-243."):
        # JBR 21.0.5 can crash in CefInitialize when opening What's New on Windows.
        command.append("-Dide.browser.jcef.enabled=false")
    if LOCALE:
        command.append("-Duebuildprogress.selftest.locale=" + LOCALE)
    if selftest:
        if IDE_BUILD.startswith("RD-261."):
            # The modal New UI tour can intercept tool window activation on a fresh 2026.1 profile.
            command.append("-Dide.experimental.ui.onboarding=false")
        command += [
            "-Duebuildprogress.selftest=true",
            "-Duebuildprogress.selftest.descriptor=" + demo.as_posix(),
            "-Duebuildprogress.selftest.log=" + SAMPLE.as_posix(),
            "-Duebuildprogress.selftest.image=" + SHOT.as_posix(),
            "-Duebuildprogress.selftest.window=" + WINDOW_SHOT.as_posix(),
            "-Duebuildprogress.selftest.filters=" + FILTER_SHOT.as_posix(),
        ]
        command.append((demo.parent / "selftest.sln").as_posix())
    print("$ " + " ".join(command))
    env = dict(os.environ, TEMP=str(SANDBOX / "tmp"), TMP=str(SANDBOX / "tmp"), RIDER_HOME=str(rider))
    return subprocess.Popen(command, cwd=SANDBOX, env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
                            creationflags=getattr(subprocess, "CREATE_NEW_PROCESS_GROUP", 0))


def read_log():
    try:
        with open(LOG, encoding="utf-8", errors="replace") as handle:
            return handle.read()
    except FileNotFoundError:
        return ""


def launch_and_wait(rider, demo):
    process = start(rider, demo is not None, demo)
    try:
        deadline = time.monotonic() + 100
        while time.monotonic() < deadline:
            text = read_log()
            if demo is not None and ("SELFTEST OK" in text or "SELFTEST FAILED" in text):
                return
            if demo is None and "Loaded custom plugins" in text:
                time.sleep(5)
                return
            if process.poll() is not None:
                print("IDE exited early with code %s" % process.returncode)
                return
            time.sleep(1)
    finally:
        if process.poll() is None:
            subprocess.run(["taskkill", "/T", "/F", "/PID", str(process.pid)],
                           stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            process.wait(timeout=15)


def main():
    selftest = "--selftest" in sys.argv
    rider = RIDER
    install(rider, selftest)
    prepare()
    started = time.time()
    if selftest:
        write_replays()
        with trusted_fixture() as demo, test_language(), test_profile():
            launch_and_wait(rider, demo)
    else:
        launch_and_wait(rider, None)
    text = read_log()
    print()
    print("log lines : %d" % len(text.splitlines()))
    for line in text.splitlines():
        if "custom plugins" in line or PLUGIN_NAME in line or PLUGIN_ID in line:
            print("  " + line.strip())

    identity = rf"(?:{re.escape(PLUGIN_ID)}|{re.escape(PLUGIN_NAME)})"
    patterns = [
        rf"SEVERE.*{identity}",
        rf"(plugin|Plugin).*(error|Error).*{identity}",
        r"Cannot find extension point",
        r"(Unknown|unknown) extension point",
        r"com\.uecpp\.(buildprogress|toolkit)\..*(Exception|Error)",
        r"CreateInstanceError",
        r"(?i)(cannot find|unknown|not found).*(UEBuildProgress\.ToolBar|MainToolbarRight|BuildSolutionBar)",
        r"(?i)UEBuildProgress\.(ToolBar|Toggle[A-Za-z]+).*(cannot find|unknown|not found)",
    ]
    problems = 0
    for pattern in patterns:
        for match in re.finditer(pattern, text):
            start_index = max(0, match.start() - 200)
            print("PROBLEM [" + pattern + "]: ..." + text[start_index:match.end() + 200].strip())
            problems += 1

    if "SELFTEST FAILED" in text or f"Plugin to blame: {PLUGIN_NAME}" in text:
        problems += 1
        print(f"PROBLEM: plugin failure in {LOG}")
    if selftest and "SELFTEST OK" not in text:
        problems += 1
        print("PROBLEM: SELFTEST OK missing from the IDE log")
    for image in (SETTINGS_SHOT, WINDOW_SHOT, FILTER_SHOT, SHOT, *[SCREENSHOTS / (name + ".png")
            for name in ("config", "runtime", "support", "packaging", "editor-control", "game-assist", "source-link")]):
        if not selftest:
            continue
        if image.is_file() and image.stat().st_mtime >= started and image.stat().st_size:
            print(f"  image: {image} ({image.stat().st_size} bytes)")
        else:
            print(f"PROBLEM: missing fresh screenshot: {image}")
            problems += 1

    if IDE_BUILD not in text:
        problems += 1
        print(f"PROBLEM: expected Rider {IDE_BUILD} in the IDE log")
    # Older Rider builds log the display name and version separately from the backend plugin ID.
    plugin_id, name, version = map(re.escape, (PLUGIN_ID, PLUGIN_NAME, VERSION))
    loaded = re.search(rf"Loaded custom plugins:.*\({plugin_id}, {version}\)", text)
    legacy = (re.search(rf"Loaded custom plugins:.*{name} \({version}\)", text)
              and re.search(rf"Idea Plugin: {plugin_id} \(", text))
    if not (loaded or legacy):
        problems += 1
        print(f"PROBLEM: Rider did not report loading {PLUGIN_ID} {VERSION}")

    print()
    print("SMOKE OK" if problems == 0 else "SMOKE FAILED (%d problems)" % problems)
    return 0 if problems == 0 else 1


if __name__ == "__main__":
    sys.exit(main())
