// Common configuration shared by the JVM/Kotlin modules: coordinates, the Java 21
// toolchain, the Maven Central repository, the JUnit 5 test platform, and the
// assertion library every module's tests use (Kotest).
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
	mavenCentral()
}

dependencies {
    implementation("io.github.oshai:kotlin-logging-jvm:7.0.3")

    testImplementation("org.slf4j:slf4j-simple:2.0.13")
    testImplementation("io.kotest:kotest-assertions-core:5.9.1")
	testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
	useJUnitPlatform()
}
