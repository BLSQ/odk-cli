# The native `odk_cli` binary (GraalVM native image): Linux x86_64, glibc 2.34+ (Debian bookworm and later).
#
#   docker build -t odk_cli .
#   docker run --rm -v "$PWD:/data" -w /data odk_cli edit -x form.xml -i submission.xml -a '{"q": "1"}'
#
# Another image takes the binary alone: `COPY --from=odk_cli /usr/local/bin/odk_cli /usr/local/bin/odk_cli`.
FROM ghcr.io/graalvm/native-image-community:17 AS build
# what `odk_cli version` prints (see build.gradle); `.git` isn't copied, so the commit is given
ARG ODK_CLI_VERSION=dev
ARG ODK_CLI_COMMIT=unknown
WORKDIR /src
COPY . .
RUN --mount=type=cache,target=/root/.gradle ./gradlew nativeCompile --no-daemon --console=plain

FROM debian:bookworm-slim
COPY --from=build /src/build/native/nativeCompile/application /usr/local/bin/odk_cli
ENTRYPOINT ["odk_cli"]
