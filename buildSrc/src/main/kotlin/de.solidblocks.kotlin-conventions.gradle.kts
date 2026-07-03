plugins {
	kotlin("jvm")
	id("de.solidblocks.spotless-conventions")
}

group = "de.solidblocks"
version = "0.0.1-SNAPSHOT"

kotlin {
	jvmToolchain(21)
}

repositories {
    mavenLocal()
	mavenCentral()
}

dependencies {
    implementation("io.github.oshai:kotlin-logging-jvm:7.0.3")

    testImplementation("ch.qos.logback:logback-classic:1.5.18")
    testImplementation("io.kotest:kotest-assertions-core:5.9.1")
	testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.12.2")
}

tasks.test {
	useJUnitPlatform {
		// Integration tests (e2e, qemu/libvirt) need real infrastructure and only
		// run when explicitly requested via -PincludeIntegration.
		if (!project.hasProperty("includeIntegration")) {
			excludeTags("integration")
		}
	}

    environment(
        mapOf(
            "AWS_ACCESS_KEY_ID" to providers.of(PassSecretValueSource::class) {
                this.parameters.path.set("solidblocks/aws/test/access_key_id")
                //this.parameters.environment.set("AWS_ACCESS_KEY_ID")
            }.get(),
            "AWS_SECRET_ACCESS_KEY" to providers.of(PassSecretValueSource::class) {
                this.parameters.path.set("solidblocks/aws/test/secret_access_key")
                //this.parameters.environment.set("AWS_SECRET_ACCESS_KEY")
            }.get(),
            "AWS_REGION" to "eu-central-1"
        )
    )


}
