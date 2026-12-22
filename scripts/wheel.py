#!/usr/bin/env -S uv run --script
# /// script
# requires-python = ">=3.10"
# dependencies = []
# ///
"""Packs the native `odk_cli` binary in a Python wheel, so that a Python project (IASO) installs it as any dependency:
uv puts it in the environment's `bin`, its version and checksum in `uv.lock`. No Python code in it, only the binary.

    uv run scripts/wheel.py dist/1.0.6/odk_cli-linux-amd64 1.0.6     # beside the binary, prints the wheel's path

Nothing in it depends on when or where it is packed (dates, paths).
"""

import argparse
import base64
import hashlib
import pathlib
import re
import zipfile

ROOT = pathlib.Path(__file__).resolve().parent.parent
METADATA = """\
Metadata-Version: 2.1
Name: odk-cli
Version: {version}
Summary: Runs ODK XForms as a form client would: fills, edits and validates submissions (native binary)
Home-page: https://github.com/BLSQ/odk-cli
License: Apache-2.0
"""
WHEEL = """\
Wheel-Version: 1.0
Generator: odk-cli scripts/wheel.py
Root-Is-Purelib: false
Tag: {tag}
"""


def python_version(version: str) -> str:
    """A release's version as is; what isn't one (`dev`, `preview-<branch>`) isn't a version for Python either."""
    return version if re.fullmatch(r"\d+\.\d+\.\d+(\.dev\d+)?", version) else "0.0.0.dev0"


def platform_tag(binary: bytes) -> str:
    """Linux x86_64 with at least the glibc the binary asks for: an older system is refused at install, not at run."""
    versions = [(int(major), int(minor)) for major, minor in re.findall(rb"GLIBC_(\d+)\.(\d+)", binary)]
    if not binary.startswith(b"\x7fELF") or not versions:
        raise SystemExit("Not a Linux binary linked to glibc")
    major, minor = max(versions)
    return f"py3-none-manylinux_{major}_{minor}_x86_64"


def write_wheel(binary_path: pathlib.Path, version: str) -> pathlib.Path:
    """The wheel (https://packaging.python.org/en/latest/specifications/binary-distribution-format/), beside the binary."""
    binary = binary_path.read_bytes()
    version = python_version(version)
    tag = platform_tag(binary)
    name = f"odk_cli-{version}"
    files = {
        f"{name}.data/scripts/odk_cli": binary,
        f"{name}.dist-info/LICENSE.md": (ROOT / "LICENSE.md").read_bytes(),
        f"{name}.dist-info/METADATA": METADATA.format(version=version).encode(),
        f"{name}.dist-info/WHEEL": WHEEL.format(tag=tag).encode(),
    }
    record = "".join(f"{path},sha256={_digest(content)},{len(content)}\n" for path, content in files.items())
    files[f"{name}.dist-info/RECORD"] = f"{record}{name}.dist-info/RECORD,,\n".encode()
    wheel = binary_path.parent / f"{name}-{tag}.whl"
    with zipfile.ZipFile(wheel, "w") as archive:
        for path, content in files.items():
            # a ZipInfo of its own: dated 1980, not today
            entry = zipfile.ZipInfo(path)
            entry.compress_type = zipfile.ZIP_DEFLATED
            entry.external_attr = (0o100755 if content is binary else 0o100644) << 16
            archive.writestr(entry, content)
    return wheel


def _digest(content: bytes) -> str:
    return base64.urlsafe_b64encode(hashlib.sha256(content).digest()).rstrip(b"=").decode()


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("binary", type=pathlib.Path)
    parser.add_argument("version", help="1.0.6; 1.0.6.dev3 for a preview; anything else gives 0.0.0.dev0")
    args = parser.parse_args()
    print(write_wheel(args.binary, args.version))


if __name__ == "__main__":
    main()
