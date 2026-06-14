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
	testImplementation("io.kotest:kotest-assertions-core:5.9.1")
	testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
	useJUnitPlatform()
}
