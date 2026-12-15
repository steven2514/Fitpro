FROM golang:1.27.3-alpine@sha256:fa3d596898d9f126af7c01d14ee7597bab3f39cccf392ef36b69fe77cd681f18 AS gosu
RUN CGO_ENABLED=0 GOTOOLCHAIN=local GOBIN=/out go install github.com/tianon/gosu@29b939aa5bd4dc588af765b8248f6e39150d2565

FROM python:3.13-slim-bookworm@sha256:f0fa218d5b06f9b9235024fa061cde2cb141f726de52134471053d2d9b5324a3 AS wheels
COPY mysql-shell-requirements.txt /requirements.txt
RUN python -m pip install --disable-pip-version-check --no-cache-dir --no-compile \
    --require-hashes --only-binary=:all: --no-deps --target /packages -r /requirements.txt

FROM mysql:8.4.13.1@sha256:dda33f32f0a2dce4cdbf3ffc3ea4db2a99d8f3fa4f22ad41986995f5b9fa46e5
RUN microdnf upgrade -y --refresh openssl openssl-libs zstd libzstd \
    && for package in openssl openssl-libs; do \
        test "$(rpm -q --qf '%{VERSION}-%{RELEASE}' "$package")" = 3.5.10-1.0.1.el9_9 || exit 1; \
    done \
    && for package in zstd libzstd; do \
        test "$(rpm -q --qf '%{VERSION}-%{RELEASE}' "$package")" = 1.5.5-1.el9_9.1 || exit 1; \
    done \
    && microdnf clean all
COPY --from=gosu /out/gosu /usr/local/bin/gosu
# Upgrade complete distributions in MySQL Shell's embedded Python 3.13.
RUN cd /usr/lib/mysqlsh/lib/python3.13/site-packages && \
    rm -r certifi certifi-2026.2.25.dist-info cryptography cryptography-46.0.5.dist-info \
          OpenSSL pyopenssl-25.3.0.dist-info urllib3 urllib3-2.6.3.dist-info && \
    if [ -d cryptography.libs ]; then rm -r cryptography.libs; fi
COPY --from=wheels /packages/ /usr/lib/mysqlsh/lib/python3.13/site-packages/
RUN gosu nobody true && \
    mysqlsh --no-defaults --pyc "import certifi, cryptography, OpenSSL, urllib3; assert (certifi.__version__, cryptography.__version__, OpenSSL.__version__, urllib3.__version__) == ('2026.11.20', '50.0.2', '26.5.1', '2.8.0'); assert OpenSSL.SSL.Context(OpenSSL.SSL.TLS_METHOD); assert urllib3.PoolManager()"
