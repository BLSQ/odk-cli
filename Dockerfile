# The native `odk_cli` binary (GraalVM native image): Linux x86_64, glibc 2.34+ (Debian bookworm and later).
#
#   docker build -t odk_cli .
#   docker run --rm -v "$PWD:/data" -w /data odk_cli edit -x form.xml -i submission.xml -a '{"q": "1"}'
#
# Another image takes the binary alone: `COPY --from=odk_cli /usr/local/bin/odk_cli /usr/local/bin/odk_cli`, or
# `docker build --target binary -o <dir> .` writes it to <dir>/odk_cli.
FROM ghcr.io/graalvm/native-image-community:17 AS build
WORKDIR /src
# Gradle, its plugins and the dependencies' jars first, in the image (not a cache mount): a layer of their own, reused
# while build.gradle doesn't change - the CI keeps it in the GitHub Actions cache
ENV GRADLE_USER_HOME=/gradle
COPY gradlew build.gradle ./
COPY gradle gradle
RUN ./gradlew downloadDependencies --no-daemon --console=plain --quiet
COPY . .
# what `odk_cli version` prints (see build.gradle); `.git` isn't copied, so the commit is given
ARG ODK_CLI_VERSION=dev
ARG ODK_CLI_COMMIT=unknown
# offline: everything comes from the layer above, a jar it lacks fails here rather than being downloaded at each build
RUN ./gradlew nativeCompile --offline --no-daemon --console=plain

FROM scratch AS binary
COPY --from=build /src/build/native/nativeCompile/application /odk_cli

FROM debian:bookworm-slim
COPY --from=build /src/build/native/nativeCompile/application /usr/local/bin/odk_cli
ENTRYPOINT ["odk_cli"]
