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

// Mockito must be loaded as a Java agent instead of self-attaching at runtime
// (self-attach is deprecated and will stop working in future JDKs). Version must
// match the mockito-core managed by the Spring Boot BOM.
val mockitoAgent = configurations.create("mockitoAgent")

val junitBom = "org.junit:junit-bom:5.12.2"

dependencies {
    implementation("io.github.oshai:kotlin-logging-jvm:7.0.3")

    testImplementation("ch.qos.logback:logback-classic:1.5.18")
    testImplementation("io.kotest:kotest-assertions-core:5.9.1")
    testImplementation(platform(junitBom))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")

    mockitoAgent("org.mockito:mockito-core:5.17.0") { isTransitive = false }
}

// testFixtures implementing JUnit extensions (e.g. blcks-provisioner-libvirt's cleanup
// extension) need the Jupiter API on their own classpath.
plugins.withId("java-test-fixtures") {
    dependencies {
        "testFixturesImplementation"(platform(junitBom))
        "testFixturesImplementation"("org.junit.jupiter:junit-jupiter-api")
    }
}

tasks.test {
	jvmArgumentProviders.add(CommandLineArgumentProvider { listOf("-javaagent:${mockitoAgent.asPath}") })

	testLogging {
		events("passed", "skipped", "failed")
		showStandardStreams = true
		exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
	}

	useJUnitPlatform {
		if (!project.hasProperty("includeIntegration") && System.getenv("TEST_INCLUDE_INTEGRATION") == null) {
			excludeTags("integration")
		}
		if (!project.hasProperty("includeE2E") && System.getenv("TEST_INCLUDE_E2E") == null) {
			excludeTags("e2e")
		}
	}

    environment(
        mapOf(
            "AWS_ACCESS_KEY_ID" to providers.of(PassSecretValueSource::class) {
                this.parameters.path.set("aws/pelle/blcks-dev/admin/access_key")
            }.get(),
            "AWS_SECRET_ACCESS_KEY" to providers.of(PassSecretValueSource::class) {
                this.parameters.path.set("aws/pelle/blcks-dev/admin/secret_access_key")
            }.get(),
            "AWS_REGION" to "eu-central-1",
            // The same token mise hands the dev stack. Named after the variable itself, so an
            // already exported HCLOUD_TOKEN (CI, or a shell mise set it in) is used as-is
            // instead of shelling out to pass.
            "HCLOUD_TOKEN" to providers.of(PassSecretValueSource::class) {
                this.parameters.path.set("hetzner/blcks/dev/hcloud_api_token")
                this.parameters.environment.set("HCLOUD_TOKEN")
            }.get()
        )
    )


}
