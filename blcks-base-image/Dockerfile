# Base image for every container image blcks builds itself.
#
# It exists to put the unprivileged account in one place: every container in a
# deployed environment runs as uid/gid 10000, and the directories bind mounted
# into them on the host are owned by the same numbers (see the docker_quadlet
# role). The account is a real passwd entry so a process that looks its own user
# up finds one, and it owns nothing outside its home directory.
ARG DEBIAN_VERSION=13-slim
ARG JRE_IMAGE=eclipse-temurin:21-jre

FROM ${JRE_IMAGE} AS jre

FROM debian:${DEBIAN_VERSION}

ARG BLCKS_UID=10000
ARG BLCKS_GID=10000

# nologin and no password: nothing is meant to log in as this account, it only
# owns the running process and the data it writes.
RUN groupadd --gid "${BLCKS_GID}" blcks \
    && useradd --uid "${BLCKS_UID}" --gid "${BLCKS_GID}" \
        --create-home --home-dir /home/blcks --shell /usr/sbin/nologin blcks \
    && apt-get update \
    && apt-get install --no-install-recommends --yes ca-certificates tzdata \
    && rm -rf /var/lib/apt/lists/*

# The JRE is copied from the vendor image rather than installed from Debian, so
# the controller keeps running on the exact build it is tested against. Only the
# runtime is taken; the vendor entrypoint that syncs the OS trust store into the
# JVM one is not, and the JRE's own cacerts is what verifies a peer.
COPY --from=jre /opt/java/openjdk /opt/java/openjdk
ENV JAVA_HOME=/opt/java/openjdk
ENV PATH=/opt/java/openjdk/bin:${PATH}

# Inherited by every image built on this one. A quadlet unit sets User= as well,
# so a container is unprivileged even when it runs an image from a vendor.
USER ${BLCKS_UID}:${BLCKS_GID}
