plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "blcks"

include("blcks-controller")
include("blcks-admin-cli")
include("blcks-base")
include("blcks-caddy")
include("blcks-cloud-api")
include("blcks-core")
include("blcks-ansible")
include("blcks-e2e")
include("blcks-frontend")
include("blcks-keycloak")
include("blcks-keycloak-theme")
include("blcks-model")
include("blcks-pki")
include("blcks-provider-ansible")
include("blcks-provider-libvirt")
include("blcks-s3")
include("blcks-storage")
include("blcks-utils")
include("blcks-victorialogs")
