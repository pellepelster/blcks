FROM docker.io/library/node:22.22.3-trixie-slim AS console
WORKDIR /web/console
COPY web/console/package.json web/console/package-lock.json ./
RUN --mount=type=cache,target=/root/.npm npm ci --no-audit --no-fund
COPY web/console ./
COPY openapi.json /openapi.json
RUN npm run build

FROM docker.io/library/node:22.22.3-trixie-slim AS apps
WORKDIR /web/apps
COPY web/apps/package.json web/apps/package-lock.json ./
RUN --mount=type=cache,target=/root/.npm npm ci --no-audit --no-fund
COPY web/apps ./
RUN npm run build

FROM docker.io/library/rust:1.100.1-slim-trixie AS build
# Needed to build OpenSSL, which encrypts the databases
RUN apt-get update \
    && apt-get install --yes --no-install-recommends make perl \
    && rm -rf /var/lib/apt/lists/*
WORKDIR /src
COPY Cargo.toml Cargo.lock ./
COPY crates crates
COPY --from=console /web/console/dist web/console/dist
COPY --from=apps /web/apps/dist web/apps/dist
RUN --mount=type=cache,target=/usr/local/cargo/registry \
    --mount=type=cache,target=/src/target \
    cargo build --release --locked && cp target/release/blcks target/release/blcks-cli /usr/local/bin/

# Adds tools to simulate network conditions, only used by the e2e tests
FROM docker.io/library/debian:trixie-slim AS e2e
RUN apt-get update \
    && apt-get install --yes --no-install-recommends conntrack curl iproute2 iputils-ping nftables \
    && rm -rf /var/lib/apt/lists/*
COPY tests/e2e/container/ /usr/local/bin/
COPY --from=build /usr/local/bin/blcks /usr/local/bin/blcks-cli /usr/local/bin/

FROM docker.io/library/debian:trixie-slim
COPY --from=build /usr/local/bin/blcks /usr/local/bin/blcks
VOLUME /data
ENTRYPOINT ["blcks", "--controller-data-dir", "/data"]
