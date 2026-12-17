#!/usr/bin/env python3
"""Compile the IDE-independent core and replay the UBT fixtures."""
from pathlib import Path
import sys
from tempfile import TemporaryDirectory

from fixtures import write_replays
from project import (FIXTURES, MAIN, OFFLINE, PACKAGE, PACKAGE_PATH, TEST_JAVA,
                     compile_java, find_rider, run_jbr)


def main():
    write_replays()
    rider = find_rider(sys.argv[1] if len(sys.argv) > 1 else None)
    text = Path(sys.argv[2]).resolve() if len(sys.argv) > 2 else FIXTURES / "ubt-build.log"
    sources = list((MAIN / "java" / PACKAGE_PATH / "core").glob("*.java"))
    sources += list((TEST_JAVA / "core").glob("*.java"))
    sources += list((MAIN / "java/com/uecpp/toolkit/model").glob("*.java"))
    sources.append(TEST_JAVA.parent / "toolkit/model/ToolkitTest.java")
    OFFLINE.mkdir(parents=True, exist_ok=True)
    with TemporaryDirectory(dir=OFFLINE) as work:
        classes = Path(work) / "tests"
        compile_java(rider, sources, classes)
        for name, fixture in (("ParserReplayTest", text), ("LogTailerTest", text),
                              ("JsonReplayTest", FIXTURES / "ubt-build.jsonl")):
            print(f"Running {name}", flush=True)
            run_jbr(rider, "java", Path(work), [
                "-cp", classes.as_posix(), f"{PACKAGE}.core.{name}", fixture.as_posix()
            ])
        run_jbr(rider, "java", Path(work), ["-cp", classes.as_posix(),
                "com.uecpp.toolkit.model.ToolkitTest", str(Path(work).as_posix())])


if __name__ == "__main__":
    main()
