plugins {
    // Auto-provisions JDK toolchains (e.g. Java 21) when not installed locally.
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "solidblocks"

include("solidblocks-controller")
include("solidblocks-admin-cli")
include("solidblocks-base")
include("solidblocks-caddy")
include("solidblocks-cloud-api")
include("solidblocks-core")
include("solidblocks-ansible")
include("solidblocks-e2e")
include("solidblocks-frontend")
include("solidblocks-keycloak")
include("solidblocks-keycloak-theme")
include("solidblocks-model")
include("solidblocks-pki")
include("solidblocks-provider-ansible")
include("solidblocks-provider-libvirt")
include("solidblocks-s3")
include("solidblocks-utils")
