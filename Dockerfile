ARG AWS_EMULATOR_VERSION=1.0.1324

# Runs on the build machine's own architecture, so building for arm64 on amd64 (or the
# reverse) needs no QEMU: it only downloads, verifies and unpacks the target's package.
FROM --platform=$BUILDPLATFORM debian:13-slim@sha256:353279db7fe205451ab3aaf24621c31ce51c344b72fc8a1e9e8003dc03833747 AS fetch
ARG TARGETARCH
ARG AWS_EMULATOR_VERSION
# https://docs.aws.amazon.com/emulator/latest/userguide/getting-started-linux.html
ARG AWS_SIGNING_KEY=98BCF336A3BE53B734E967C52E5BF49BD940F624
RUN apt-get update \
    && apt-get install -y --no-install-recommends ca-certificates curl gpg gpg-agent
WORKDIR /work
RUN set -eu; \
    base=https://downloads.aws.com/aws-emulator/packages/aws-emulator/LTS; \
    deb="aws-emulator_${AWS_EMULATOR_VERSION}-1_${TARGETARCH}.deb"; \
    curl -fsSL --retry 3 -o emulator.deb "$base/$deb"; \
    curl -fsSL --retry 3 -o emulator.deb.sig "$base/$deb.sig"; \
    curl -fsSL --retry 3 -o key.asc https://downloads.aws.com/keys/gpg/current.asc; \
    gpg --batch --import key.asc; \
    gpg --batch --status-fd 1 --verify emulator.deb.sig emulator.deb > status; \
    grep -q "VALIDSIG .* ${AWS_SIGNING_KEY}\$" status; \
    dpkg-deb -x emulator.deb /out; \
    cp /usr/share/common-licenses/GPL-3 /usr/share/common-licenses/LGPL-3 /out/opt/aws-emulator/; \
    mkdir -p /out/home/emulator

# No RUN below this line: the target architecture's binaries are never executed at build time.
FROM public.ecr.aws/amazonlinux/amazonlinux:2023-minimal@sha256:138685be79ef19677fccb868f07b3a84c57df58d9a7bef2b9fa1b63af2cf7d72
ARG AWS_EMULATOR_VERSION
LABEL org.opencontainers.image.title="aws-emulator" \
      org.opencontainers.image.description="Unofficial image of the AWS Emulator for integration tests" \
      org.opencontainers.image.source="https://github.com/ag-libs/aws-emulator" \
      org.opencontainers.image.version="${AWS_EMULATOR_VERSION}"
COPY --from=fetch /out/opt/aws-emulator /opt/aws-emulator
COPY --from=fetch --chown=1000:1000 /out/home/emulator /home/emulator
ENV HOME=/home/emulator \
    EMULATOR_BIND_ADDRESS=0.0.0.0 \
    EMULATOR_TELEMETRY=off
USER 1000
EXPOSE 9297
HEALTHCHECK --interval=5s --timeout=3s --start-period=30s --start-interval=250ms \
    CMD ["curl", "-fsS", "--cacert", "/home/emulator/.aws/emulator/9297/ca.pem", "https://127.0.0.1:9297/__admin/health"]
ENTRYPOINT ["/opt/aws-emulator/bin/aws-emulator"]
