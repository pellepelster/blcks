ARG KEYCLOAK_VERSION=26.4

# The Keycloak image is a `FROM scratch` micro image with no package manager,
# so `curl` (used by the container healthcheck) is staged in from a UBI builder:
# install it into an isolated rootfs here, then copy that rootfs into the image.
FROM registry.access.redhat.com/ubi9 AS curl-build
RUN mkdir -p /mnt/rootfs && \
    dnf install --installroot /mnt/rootfs curl \
        --releasever 9 --setopt install_weak_deps=false --nodocs -y && \
    dnf --installroot /mnt/rootfs clean all

FROM quay.io/keycloak/keycloak:${KEYCLOAK_VERSION}

COPY --from=curl-build /mnt/rootfs /

COPY keycloak-theme-for-kc-all-other-versions.jar /opt/keycloak/providers/

# Solidblocks-branded HTML email theme provider (selected via the realm's emailTheme).
COPY blcks-email-theme.jar /opt/keycloak/providers/

RUN /opt/keycloak/bin/kc.sh build
