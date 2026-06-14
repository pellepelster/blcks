plugins {
	kotlin("jvm") version "2.1.21"
	kotlin("plugin.spring") version "2.1.21"
	id("org.springframework.boot") version "3.5.6"
	id("io.spring.dependency-management") version "1.1.7"
	id("org.springdoc.openapi-gradle-plugin") version "1.9.0"
}

group = "io.pelle"
version = "0.0.1-SNAPSHOT"

java {
	toolchain {
		languageVersion = JavaLanguageVersion.of(21)
	}
}

kotlin {
	jvmToolchain(21)
	compilerOptions {
		freeCompilerArgs.add("-Xjsr305=strict")
	}
}

repositories {
	mavenCentral()
}

dependencies {
	implementation("org.springframework.boot:spring-boot-starter-web")
	implementation("org.springframework.boot:spring-boot-starter-jooq")
	implementation("org.springdoc:springdoc-openapi-starter-webmvc-ui:2.8.9")
	implementation("org.keycloak:keycloak-admin-client:26.0.4")
	implementation(project(":blcks-model"))
	implementation("org.liquibase:liquibase-core")
	runtimeOnly("org.postgresql:postgresql")
	// Kotlin support for Jackson (data-class (de)serialization) and reflection.
	implementation("com.fasterxml.jackson.module:jackson-module-kotlin")
	implementation("org.jetbrains.kotlin:kotlin-reflect")
	developmentOnly("org.springframework.boot:spring-boot-devtools")
	testImplementation("org.springframework.boot:spring-boot-starter-test")
	testImplementation("io.kotest:kotest-assertions-core:5.9.1")
	testImplementation("org.testcontainers:junit-jupiter")
	testImplementation("com.github.dasniko:testcontainers-keycloak:3.6.0")
	testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
	useJUnitPlatform()
	// Testcontainers' docker-java client defaults to an old API version (1.32)
	// that recent Docker daemons reject. Setting DOCKER_HOST forces the
	// environment-based strategy, and the `api.version` system property (which
	// docker-java reads) pins a version both client and daemon support.
	if (System.getenv("DOCKER_HOST") == null) {
		environment("DOCKER_HOST", "unix:///var/run/docker.sock")
	}
	systemProperty("api.version", "1.44")
}

// Configures the springdoc plugin's `generateOpenApiDocs` task, which boots the
// app and writes the OpenAPI spec consumed by the frontend client generator.
openApi {
	outputDir.set(layout.buildDirectory.dir("openapi").get().asFile)
	outputFileName.set("openapi.json")
	// The app now requires a Postgres datasource; boot it under the `openapi`
	// profile (Liquibase off, lazy init) so the spec can be dumped without a DB.
	customBootRun {
		systemProperties.put("spring.profiles.active", "openapi")
	}
}
