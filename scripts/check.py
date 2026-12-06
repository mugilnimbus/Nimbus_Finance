#!/usr/bin/env python3
# /// script
# requires-python = ">=3.10"
# ///
"""Run every check this project has, in order, and say which one failed.

    uv run scripts/check.py            all checks
    uv run scripts/check.py --android  only the Android checks
    uv run scripts/check.py --server   only the server checks
    uv run scripts/check.py --docs     only the documentation link check

Exit code 0 when every check passes, 1 when one fails.

The Android checks need JDK 17 or newer, the Android SDK (ANDROID_HOME) and the Nimbus AI
contract in the .packages folder beside this repository (see the README Development table).
The server checks use a local JDK 17, or a JDK 17 container when the computer has none.
"""
import argparse
import importlib.util
import os
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
WINDOWS = os.name == "nt"
# A full path: Windows does not look for a bare program name in the working directory of the new process.
GRADLEW = str(ROOT / "android" / ("gradlew.bat" if WINDOWS else "gradlew"))


def android() -> list[tuple[str, bool]]:
    contract = Path(os.environ.get("NIMBUS_CONTRACT_REPOSITORY") or ROOT.parent / ".packages")
    if not (contract / "com" / "nimbus" / "mobile" / "nimbus-ai-contract").is_dir():
        print(f"The Nimbus AI contract is not in {contract}. Publish it first (README, Development).")
        return [("Android", False)]
    command = [GRADLEW, ":app:testDebugUnitTest", ":app:lintDebug", ":app:assembleDebug", "--dependency-verification=strict"]
    return [("Android unit tests, lint, debug APK", step(command, ROOT / "android"))]


def server() -> list[tuple[str, bool]]:
    # The server setup script owns the JDK 17 search and the container fallback.
    spec = importlib.util.spec_from_file_location("venusta", ROOT / "server" / "scripts" / "venusta.py")
    venusta = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(venusta)
    print("\n== Server tests and jar", flush=True)
    try:
        venusta.build_server(skip_tests=False)
        return [("Server tests and jar", True)]
    except (subprocess.CalledProcessError, venusta.SetupError) as error:
        print(error)
        return [("Server tests and jar", False)]


def docs() -> list[tuple[str, bool]]:
    print("\n== Documentation links", flush=True)
    files = subprocess.run(["git", "ls-files", "-co", "--exclude-standard", "*.md"], cwd=ROOT, capture_output=True, text=True).stdout.split()
    broken = []
    for name in files:
        path = ROOT / name
        if not path.exists():
            continue
        for target in re.findall(r"\]\(([^)\s]+)\)", path.read_text(encoding="utf-8")):
            if target.startswith(("http", "mailto:", "#")):
                continue
            if not (path.parent / target.split("#")[0]).exists():
                broken.append(f"{name}: {target}")
    for line in broken:
        print(f"   broken link {line}")
    return [("Documentation links", not broken)]


def step(command: list[str], cwd: Path) -> bool:
    print(f"\n== {' '.join(command)} (in {cwd.relative_to(ROOT)})", flush=True)
    return subprocess.run(command, cwd=cwd).returncode == 0


def main() -> None:
    parser = argparse.ArgumentParser(description="Run the project checks.")
    for name in ("android", "server", "docs"):
        parser.add_argument(f"--{name}", action="store_true", help=f"run only the {name} checks")
    args = parser.parse_args()
    chosen = [name for name in ("docs", "android", "server") if getattr(args, name)] or ["docs", "android", "server"]
    results = [result for name in chosen for result in globals()[name]()]
    print()
    for what, passed in results:
        print(f"{'pass' if passed else 'FAIL'}  {what}")
    failed = [what for what, passed in results if not passed]
    if failed:
        print(f"\nFailed: {', '.join(failed)}. The output above each one shows why.")
        sys.exit(1)
    print(f"\nAll {len(results)} checks passed.")


if __name__ == "__main__":
    main()
