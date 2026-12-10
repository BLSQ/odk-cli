#!/usr/bin/env bash
# The tests twice:
#   1. on the JVM: `./gradlew check` - every test, checkstyle, the minimum coverage;
#   2. against a native binary: the `com.bluesquare.iaso` cases (MainTest, InstanceEditor*Test) through odk_cli, as
#      IASO calls it - what the JVM can't see (native-image reflection config, resources, encodings).
#
#   scripts/test.sh                          # builds the binary first: dist/dev/ (Docker, a few minutes)
#   scripts/test.sh dist/1.0.4/odk_cli-linux-amd64
#   ODK_CLI_BINARY=path/to/odk_cli scripts/test.sh
#
# Reports: build/reports/tests/{test,native}/index.html (Gradle's), and build/reports/tests/cases.md, every case with
# its result on the JVM and against the binary (scripts/test_report.py), written even when a run fails.
set -euo pipefail
cd "$(dirname "$0")/.."

binary=${1:-${ODK_CLI_BINARY:-}}
if [[ -z "$binary" ]]; then
    uv run scripts/release.py build dev
    binary=dist/dev/odk_cli-linux-amd64
fi
binary=$(realpath "$binary")
rm -rf build/test-results/native build/test-cases
trap 'uv run scripts/test_report.py' EXIT

echo "== 1/2 JVM: ./gradlew check"
env -u ODK_CLI_BINARY ./gradlew check --console=plain

echo "== 2/2 native binary: $binary"
# MainVersionTest expects what the binary says it was built from (`odk_cli version`, see build.gradle)
version_json=$("$binary" version)
ODK_CLI_VERSION=$(jq -r .version <<<"$version_json") ODK_CLI_COMMIT=$(jq -r .commit <<<"$version_json") \
    ODK_CLI_BINARY="$binary" ./gradlew test --console=plain --tests 'com.bluesquare.iaso.*'
