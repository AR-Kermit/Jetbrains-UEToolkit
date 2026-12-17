"""Generate deterministic UBT replays without recording any developer's environment."""
from datetime import datetime, timedelta
import json

from project import FIXTURES


def diagnostic(index):
    plugin = ("Harbor", "Beacon", "Weather")[index % 3]
    path = rf"D:\Projects\SampleGame\Plugins\{plugin}\Source\{plugin}View{index % 20}.cpp"
    # A long diagnostic exercises horizontal scrolling and the detail preview.
    return (f"{path}({index + 10}): warning C4996: '{plugin}View::DrawLegacy' is deprecated. "
            f"Use DrawPreview with a valid viewport context for the {plugin} overlay. "
            "The old drawing function will be removed after the next update. "
            "Check the preview in both the editor and the standalone game.")


def module_actions(name, units):
    for i in range(1, units + 1):
        yield f"Compile [x64] Module.{name}.{i}.cpp"
    yield f"Link [x64] UnrealEditor-{name}.lib"
    yield f"Link [x64] UnrealEditor-{name}.dll"


def editor_actions():
    # 80 resources, 236 compilations, 160 links and one metadata write.
    modules = [f"SampleModule{i}" for i in range(76)]
    modules.extend(["Harbor", "Beacon", "Weather", "SampleGameEditor"])
    for i, name in enumerate(modules):
        yield f"Resource {name}.rc2"
        yield from module_actions(name, 2 if i < 4 else 3)
    yield "WriteMetadata SampleGameEditor.target [NoUba]"


def text_lines():
    yield r'Running UnrealBuildTool: dotnet "UnrealBuildTool.dll" SampleGameEditor Win64 Development -Project="D:\Projects\SampleGame\SampleGame.uproject"'
    yield "Building 66 actions with 4 processes..."
    actions = ["Resource Default.rc2", *module_actions("SampleGame", 30),
               *module_actions("SampleGameEditor", 30), "WriteMetadata SampleGameEditor.target [NoUba]"]
    for i, action in enumerate(actions, 1):
        yield f"[{i}/66] {action}"
        yield diagnostic(i)
        yield diagnostic(i)  # A second translation unit reports the same warning.
        yield "\tDrawLegacy();"
        yield "\t^"
    yield r"D:\Projects\SampleGame\SampleGame.uproject: warning: missing optional sample module"
    yield r"Output binary: C:\Unreal\UE_5\Engine\Binaries\Win64\UnrealEditor.exe"
    yield "Result: Succeeded"


def json_lines():
    start = datetime(2025, 1, 1, 9)

    def entry(seconds, message, level="Information", **extra):
        stamp = (start + timedelta(seconds=seconds)).isoformat()
        return json.dumps(dict(time=stamp, level=level, message=message, **extra))

    yield entry(0, "Running from a path with a long directory name", "Warning")
    yield entry(0, "Building UnrealEditor - SampleGameEditor - Win64 - Development")
    for i in range(1, 8):
        yield entry(0, f"SampleGame does not list SampleModule{i} as a dependency", "Warning")
    yield entry(0, "Using Unreal Build Accelerator local executor to run 477 actions")
    for i, action in enumerate(editor_actions(), 1):
        seconds = i * 435 // 477
        warning = action.startswith("Compile")
        yield entry(seconds, f"[{i}/477] {action}", "Warning" if warning else "Information")
        if warning:
            # Exercise duplicate diagnostics, multiline warnings and a log longer than 5,000 rows.
            for offset in range(6):
                index = (i + offset) % 110
                yield entry(seconds, diagnostic(index), "Warning", line=0, lineCount=4)
                yield entry(seconds, "\tDrawLegacy();", "Warning", line=1, lineCount=4)
                yield entry(seconds, "\t^", "Warning", line=2, lineCount=4)
                yield entry(seconds, "备注：请使用 DrawPreview", "Warning", line=3, lineCount=4)
    yield entry(435, "Result: Succeeded")
    yield entry(435, "Total execution time: 435.00 seconds")


def write_replays():
    FIXTURES.mkdir(parents=True, exist_ok=True)
    for name, lines in (("ubt-build.log", text_lines()), ("ubt-build.jsonl", json_lines())):
        (FIXTURES / name).write_text("\n".join(lines) + "\n", encoding="utf-8")


if __name__ == "__main__":
    write_replays()
