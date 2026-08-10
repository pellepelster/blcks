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

configurations.all {
    // de.solidblocks:ssh drags in bcprov-ext-jdk18on:1.77, whose classes duplicate
    // bcprov-jdk18on but under a different module id, so version conflict resolution
    // cannot unify them. In the controller image both jars land on the classpath and
    // the alphabetically-first 1.77 ext jar wins, breaking bcpkix 1.81
    // (NoSuchFieldError: NISTObjectIdentifiers.id_ml_dsa_44). The plain bcprov is a
    // full replacement, the ext build only adds exotic algorithms nothing uses.
    exclude(group = "org.bouncycastle", module = "bcprov-ext-jdk18on")
}

// Mockito must be loaded as a Java agent instead of self-attaching at runtime
// (self-attach is deprecated and will stop working in future JDKs). Version must
// match the mockito-core managed by the Spring Boot BOM.
val mockitoAgent = configurations.create("mockitoAgent")

dependencies {
    implementation("io.github.oshai:kotlin-logging-jvm:7.0.3")

    testImplementation("ch.qos.logback:logback-classic:1.5.18")
    testImplementation("io.kotest:kotest-assertions-core:5.9.1")
	testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.12.2")

    mockitoAgent("org.mockito:mockito-core:5.17.0") { isTransitive = false }
}

tasks.test {
	jvmArgumentProviders.add(CommandLineArgumentProvider { listOf("-javaagent:${mockitoAgent.asPath}") })

	testLogging {
		events("passed", "skipped", "failed")
		showStandardStreams = true
		exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
	}

	useJUnitPlatform {
		// Integration tests (e2e, qemu/libvirt) need real infrastructure and only
		// run when explicitly requested via -PincludeIntegration.
		if (!project.hasProperty("includeIntegration") && System.getenv("INCLUDE_INTEGRATION") == null) {
			excludeTags("integration")
		}
	}

    environment(
        mapOf(
            "AWS_ACCESS_KEY_ID" to providers.of(PassSecretValueSource::class) {
                this.parameters.path.set("aws/pelle/blcks-dev/admin/access_key")
                //this.parameters.environment.set("AWS_ACCESS_KEY_ID")
            }.get(),
            "AWS_SECRET_ACCESS_KEY" to providers.of(PassSecretValueSource::class) {
                this.parameters.path.set("aws/pelle/blcks-dev/admin/secret_access_key")
                //this.parameters.environment.set("AWS_SECRET_ACCESS_KEY")
            }.get(),
            "AWS_REGION" to "eu-central-1"
        )
    )


}
