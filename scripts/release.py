#!/usr/bin/env -S uv run --script
# /// script
# requires-python = ">=3.10"
# dependencies = []
# ///
"""Builds the native `odk_cli` binary locally, with the Dockerfile, its checksum and its Python wheel.

    uv run scripts/release.py build 1.0.6     # dist/1.0.6/odk_cli-linux-amd64, its .sha256 and its wheel
    uv run scripts/release.py build dev       # what scripts/test.sh runs the cases against

Publishing is the Release workflow's job (.github/workflows/release.yml): GitHub releases, see the README.
"""

import argparse
import hashlib
import pathlib
import subprocess

from wheel import write_wheel

BINARY = "odk_cli-linux-amd64"
ROOT = pathlib.Path(__file__).resolve().parent.parent


def dist(version: str) -> pathlib.Path:
    return ROOT / "dist" / version


def sha256(path: pathlib.Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as binary:
        for chunk in iter(lambda: binary.read(1 << 20), b""):
            digest.update(chunk)
    return digest.hexdigest()


def build(version: str) -> None:
    """The binary from the Dockerfile (GraalVM native image, linux/amd64), its checksum in `sha256sum` format, and its wheel."""
    image = f"odk_cli:{version}"
    commit = subprocess.run(["git", "rev-parse", "HEAD"], cwd=ROOT, check=True, capture_output=True, text=True).stdout
    dirty = subprocess.run(["git", "status", "--porcelain"], cwd=ROOT, check=True, capture_output=True, text=True).stdout
    # what `odk_cli version` prints (see build.gradle)
    build_args = ["--build-arg", f"ODK_CLI_VERSION={version}"]
    build_args += ["--build-arg", f"ODK_CLI_COMMIT={commit.strip()}{'-dirty' if dirty.strip() else ''}"]
    subprocess.run(["docker", "build", "--platform", "linux/amd64", *build_args, "-t", image, str(ROOT)], check=True)
    container = subprocess.run(["docker", "create", image], check=True, capture_output=True, text=True).stdout.strip()
    target = dist(version)
    target.mkdir(parents=True, exist_ok=True)
    binary = target / BINARY
    try:
        subprocess.run(["docker", "cp", f"{container}:/usr/local/bin/odk_cli", str(binary)], check=True)
    finally:
        subprocess.run(["docker", "rm", container], check=True, capture_output=True)
    binary.chmod(0o755)
    (target / f"{BINARY}.sha256").write_text(f"{sha256(binary)}  {BINARY}\n")
    print(f"{binary} ({binary.stat().st_size} bytes), sha256 {sha256(binary)}")
    print(write_wheel(binary, version))


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    commands = parser.add_subparsers(dest="command", required=True)
    build_parser = commands.add_parser("build", help="build the binary, its checksum and its wheel into dist/<version>/")
    build_parser.add_argument("version")
    args = parser.parse_args()
    build(args.version)


if __name__ == "__main__":
    main()
