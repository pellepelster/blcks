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

plugins.withId("java-test-fixtures") {
    dependencies {
        "testFixturesImplementation"(platform(junitBom))
        "testFixturesImplementation"("org.junit.jupiter:junit-jupiter-api")
    }
}

val passSecrets =
    gradle.sharedServices.registerIfAbsent("passSecrets", PassSecrets::class) {
        parameters.storeDir.set(rootProject.layout.projectDirectory.dir("secrets"))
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
		// hetzner-tagged tests bill a real cloud account and need the dev stack's log
		// store tunnelled, so including the integration tests is not enough to opt in
		if (!project.hasProperty("includeHetzner") && System.getenv("TEST_INCLUDE_HETZNER") == null) {
			excludeTags("hetzner")
		}
	}

    environment("AWS_REGION", "eu-central-1")

    usesService(passSecrets)

    doFirst {
        val secrets = passSecrets.get()
        environment("AWS_ACCESS_KEY_ID", secrets.secret("aws/pelle/blcks-dev/admin/access_key"))
        environment("AWS_SECRET_ACCESS_KEY", secrets.secret("aws/pelle/blcks-dev/admin/secret_access_key"))
        environment("HCLOUD_TOKEN", secrets.secret("hetzner/blcks/dev/hcloud_api_token", "HCLOUD_TOKEN"))
    }

}
