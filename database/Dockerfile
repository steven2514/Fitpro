FROM golang:1.27.3-alpine@sha256:fa3d596898d9f126af7c01d14ee7597bab3f39cccf392ef36b69fe77cd681f18 AS gosu
RUN CGO_ENABLED=0 GOTOOLCHAIN=local GOBIN=/out go install github.com/tianon/gosu@29b939aa5bd4dc588af765b8248f6e39150d2565

FROM mysql:8.4.13.1@sha256:dda33f32f0a2dce4cdbf3ffc3ea4db2a99d8f3fa4f22ad41986995f5b9fa46e5
COPY --from=gosu /out/gosu /usr/local/bin/gosu
RUN gosu nobody true
