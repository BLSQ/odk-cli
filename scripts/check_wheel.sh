#!/usr/bin/env bash
# Installs the wheel with uv, as IASO does, in an environment of its own: it must give the binary the cases ran
# against, executable.
#
#   scripts/check_wheel.sh dist/1.0.6/odk_cli-1.0.6-py3-none-manylinux_2_34_x86_64.whl dist/1.0.6/odk_cli-linux-amd64
set -euo pipefail
wheel=$1
binary=$2

environment=$(mktemp -d)
trap 'rm -rf "$environment"' EXIT
uv venv --quiet "$environment"
uv pip install --quiet --no-index --python "$environment" "$wheel"
cmp "$environment/bin/odk_cli" "$binary"
"$environment/bin/odk_cli" version
