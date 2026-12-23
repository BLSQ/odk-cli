#!/bin/sh
# Spike: odk_cli's `fake` as WebAssembly (GraalVM Web Image, experimental), for a page without a backend.
#
#   ./gradlew jar && web/build.sh /path/to/binaryen-version_NNN
#
# Writes web/dist/odkfakeweb.js (the launcher) and web/dist/odkfakeweb.js.wasm, next to web/index.html's copy.
# Needs Oracle GraalVM 25.1+ (Web Image is in Oracle GraalVM only) and Binaryen 119+ (`wasm-as`).
set -eu
BINARYEN=${1:?the Binaryen folder (with bin/wasm-as)}
IMAGE=container-registry.oracle.com/graalvm/native-image:25i6
ROOT=$(cd "$(dirname "$0")/.." && pwd)
mkdir -p "$ROOT/web/dist"
docker run --rm --user "$(id -u):$(id -g)" -e HOME=/tmp -v "$ROOT:/src" -v "$(cd "$BINARYEN" && pwd):/opt/binaryen:ro" -w /src/web/dist --entrypoint sh "$IMAGE" -c '
  set -eu
  export PATH=/opt/binaryen/bin:$PATH
  mkdir -p /tmp/classes
  javac --add-modules org.graalvm.webimage.api -cp /src/odk_validate/bin/odk-validate-1.0.jar -d /tmp/classes /src/web/OdkFakeWeb.java
  native-image --tool:svm-wasm --add-modules org.graalvm.webimage.api \
    -cp /tmp/classes:/src/odk_validate/bin/odk-validate-1.0.jar -o odkfakeweb OdkFakeWeb
  rm -f odkfakeweb.js.wat  # the text form, for debugging: hundreds of MB
'
cp "$ROOT/web/index.html" "$ROOT/web/dist/"
ls -l "$ROOT/web/dist"
