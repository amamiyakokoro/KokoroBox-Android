#!/usr/bin/env python3
"""Reject native outputs that do not match the app's JNI bridge or Mihomo checkout."""

import argparse
import json
import os
from pathlib import Path
import re
import subprocess


RETIRED_NAMESPACE = "com/github/yumelira/yumebox/core/bridge"
MIHOMO_MODULE = "github.com/metacubex/mihomo"


def jni_symbol(class_name: str, method_name: str) -> bytes:
    return f"Java_{class_name.replace('/', '_')}_{method_name}".encode()


def contains_retired_namespace(contents: bytes) -> bool:
    return any(
        marker.encode() in contents
        for marker in (
            RETIRED_NAMESPACE,
            RETIRED_NAMESPACE.replace("/", "_"),
            RETIRED_NAMESPACE.replace("/", "."),
        )
    )


def relative_path(path: Path, root: Path) -> str:
    return os.path.relpath(path, root)


def verify_mihomo(root: Path, libraries: list[Path], failures: list[str]) -> None:
    config = dict(line.strip().split("=", 1) for line in (root / "kernel.properties").read_text().splitlines()
                  if line.startswith("external.mihomo.") and "=" in line)
    revision = config.get("external.mihomo.branch", "").strip()
    directory = config.get("external.mihomo.dir", "").strip()
    if not revision or not directory:
        failures.append("Missing Mihomo revision or source directory in kernel.properties")
        return

    # go.work replaces the version from go.mod with a local checkout. Verify both:
    # the version alone cannot tell whether the intended source was used.
    source = (root / directory).resolve()
    tagged = re.fullmatch(r"v[0-9]+\.[0-9]+\.[0-9]+(?:[-+].+)?", revision) is not None
    ref = f"refs/{'tags' if tagged else 'heads'}/{revision}"
    source_sha = None
    if not (source / ".git").exists():
        failures.append(f"Missing Mihomo Git checkout at {directory}")
    else:
        result = subprocess.run(
            ["git", "-C", str(source), "rev-parse", "HEAD", f"{ref}^{{commit}}"],
            text=True, capture_output=True,
        )
        commits = result.stdout.splitlines()
        if result.returncode or len(commits) != 2 or commits[0] != commits[1]:
            failures.append(f"Mihomo checkout at {directory} does not match {ref}")
        else:
            source_sha = commits[0]

    for library in libraries:
        relative = relative_path(library, root)
        if not library.is_file():
            failures.append(f"Missing {relative}")
            continue
        contents = library.read_bytes()
        if b"\0startTunWithError\0" not in contents:
            failures.append(f"{relative} does not export startTunWithError")
        if contains_retired_namespace(contents):
            failures.append(f"{relative} still contains the retired Yumebox JNI namespace")
        result = subprocess.run(
            ["go", "version", "-m", "-json", str(library)], text=True, capture_output=True,
        )
        try:
            info = json.loads(result.stdout) if result.returncode == 0 else {}
        except json.JSONDecodeError:
            info = {}
        dependency = next((dep for dep in info.get("Deps") or [] if dep["Path"] == MIHOMO_MODULE), None)
        if not dependency:
            failures.append(f"{relative} has no readable Mihomo build information")
            continue
        version = dependency.get("Version")
        # Alpha and Smart use a branch replacement with a release version in go.mod.
        if tagged and version != revision:
            failures.append(f"{relative} uses Mihomo {version}, expected {revision}")
        replacement = dependency.get("Replace", {}).get("Path", "")
        if not replacement or (root / replacement).resolve() != source:
            failures.append(f"{relative} was not built with the Mihomo checkout at {directory}")
        tags = next((s["Value"] for s in info.get("Settings") or [] if s["Key"] == "-tags"), "")
        if source_sha and f"kokorobox_mihomo_{source_sha}" not in tags.split(","):
            failures.append(f"{relative} does not match Mihomo source commit {source_sha}")


def verify_bridge(args: argparse.Namespace, failures: list[str]) -> None:
    callback_class = args.callback_class_name.encode()
    retired_namespace = RETIRED_NAMESPACE.encode()
    startup_symbol = jni_symbol(args.bridge_class_name, "nativeStartTunWithError")
    required_methods = ("nativeCompilePreview", "nativeCompileToFile")

    cpp_source = args.cpp_source.read_bytes()
    if b'"' + callback_class + b'"' not in cpp_source:
        failures.append(f"Native bridge source does not reference {args.callback_class_name}")
    if startup_symbol not in cpp_source:
        failures.append(f"Native bridge source does not export {startup_symbol.decode()}")
    if retired_namespace in cpp_source:
        failures.append("Native bridge source still contains the retired Yumebox JNI namespace")

    rust_source = args.rust_source.read_bytes()
    for method_name in required_methods:
        symbol = jni_symbol(args.bridge_class_name, method_name)
        if symbol not in rust_source:
            failures.append(f"Rust compiler source does not export {symbol.decode()}")

    for library in args.bridge_libraries:
        relative = relative_path(library, args.root)
        if not library.is_file():
            failures.append(f"Missing {relative}")
            continue

        contents = library.read_bytes()
        if callback_class not in contents:
            failures.append(f"{relative} has a stale JNI namespace")
        if startup_symbol + b"\0" not in contents:
            failures.append(f"{relative} does not export {startup_symbol.decode()}")
        if contains_retired_namespace(contents):
            failures.append(f"{relative} still contains the retired Yumebox JNI namespace")

    for library in args.override_libraries:
        relative = relative_path(library, args.root)
        if not library.is_file():
            failures.append(f"Missing {relative}")
            continue

        contents = library.read_bytes()
        for method_name in required_methods:
            symbol = jni_symbol(args.bridge_class_name, method_name)
            if symbol not in contents:
                failures.append(f"{relative} does not export {symbol.decode()}")
        if contains_retired_namespace(contents):
            failures.append(f"{relative} still contains the retired Yumebox JNI namespace")


def main() -> int:
    mode = argparse.ArgumentParser(add_help=False)
    mode.add_argument("--mihomo-only", action="store_true", help="Check Go outputs before installing them")
    parser = argparse.ArgumentParser(description=__doc__, parents=[mode])
    parser.add_argument("--root", type=Path, required=True)
    parser.add_argument("--other-libraries", type=Path, nargs="+", required=True)
    if not mode.parse_known_args()[0].mihomo_only:
        parser.add_argument("--cpp-source", type=Path, required=True)
        parser.add_argument("--rust-source", type=Path, required=True)
        parser.add_argument("--bridge-class-name", required=True)
        parser.add_argument("--callback-class-name", required=True)
        parser.add_argument("--bridge-libraries", type=Path, nargs="+", required=True)
        parser.add_argument("--override-libraries", type=Path, nargs="+", required=True)
    args = parser.parse_args()

    failures: list[str] = []
    if not args.mihomo_only:
        verify_bridge(args, failures)
    try:
        verify_mihomo(args.root, args.other_libraries, failures)
    except OSError as error:
        failures.append(f"Unable to verify Mihomo: {error}")

    if failures:
        for failure in failures:
            print(f"error: {failure}")
        print("Run: kotlin scripts/native-build.main.kts --all")
        return 1

    return 0


if __name__ == "__main__":
    raise SystemExit(main())
