plugins {
	// Auto-provisions JDK toolchains (e.g. Java 21) when not installed locally.
	id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "blcks"

include("blcks-backend")
include("blcks-e2e")
include("blcks-frontend")
include("blcks-keycloak")
include("blcks-model")
