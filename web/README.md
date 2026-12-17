# Spike: `fake` in the browser (GraalVM Web Image)

A static page that makes fake submissions without a backend: odk_cli's `fake` compiled to WebAssembly with GraalVM's
Web Image (experimental), the form never leaving the browser.

    ./gradlew jar
    web/build.sh /path/to/binaryen-version_134.a     # Binaryen 119+, https://github.com/WebAssembly/binaryen/releases
    cd web/dist && python3 -m http.server 8765       # then http://localhost:8765 (not file://)

- `OdkFakeWeb.java`: the entry point, exports `globalThis.odkFake(request)`; the request and response are
  `com.bluesquare.iaso.FakeJson`'s (JSON in, JSON out, tested on the JVM).
- `build.sh`: Oracle GraalVM 25.6 (`container-registry.oracle.com/graalvm/native-image:25i6`; Web Image is in Oracle
  GraalVM 25.1+ only), `native-image --tool:svm-wasm`, about 30 s.
- `index.html`: the form's XML and CSV attachments, the options, a zip of the submissions.

## Findings (2026-12-17)

- Built on the first try, the same jar and `resources/META-INF/native-image` config as the native binary.
- `odkfakeweb.js.wasm`: 16 MB, 6.1 MB gzipped (what a browser downloads from a server compressing it); the launcher
  `odkfakeweb.js` 110 KB. Jackson and the YAML libraries are in it (listed in reflect-config.json), not used by `fake`.
- Same submissions as the CLI, byte for byte but the instanceID and timestamps: the four PMNS quality forms (PDSS),
  same seeds.
- Node 22 (`--experimental-wasm-exnref`): ready in 0.3 s, a submission of the 78-question PMNS form in 150 ms, the
  next ones ~50 ms. Chromium: 20 submissions in 1 s.
- Needs WebAssembly GC and exception handling: recent Chrome, Firefox, Safari.
