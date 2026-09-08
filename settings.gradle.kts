plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "blcks"

include("blcks-controller")
include("blcks-admin-cli")
include("blcks-api")
include("blcks-base")
include("blcks-base-image")
include("blcks-caddy")
include("blcks-cli")
include("blcks-core")
include("blcks-ansible")
include("blcks-e2e")
include("blcks-hetzner-cloud")
include("blcks-infra-test")
include("blcks-frontend")
include("blcks-keycloak")
include("blcks-keycloak-theme")
include("blcks-model")
include("blcks-pki")
include("blcks-provisioner-ansible")
include("blcks-provisioner-aws")
include("blcks-provisioner-hetzner")
include("blcks-provisioner-libvirt")
include("blcks-provisioner-postgresql")
include("blcks-s3")
include("blcks-syft")
include("blcks-ssh")
include("blcks-storage")
include("blcks-utils")
include("blcks-victorialogs")
