plugins {
	`kotlin-dsl`
}

repositories {
	mavenCentral()
	gradlePluginPortal()
}

dependencies {
	// Lets the precompiled `de.solidblocks.kotlin-conventions` plugin apply
	// `kotlin("jvm")` without repeating the version in every module. Declaring it
	// once here is also Gradle's recommended fix for the "Kotlin plugin loaded
	// multiple times in different subprojects" warning.
	implementation("org.jetbrains.kotlin:kotlin-gradle-plugin:2.1.21")
	// Backs the precompiled `de.solidblocks.spotless-conventions` plugin.
	implementation("com.diffplug.spotless:spotless-plugin-gradle:7.0.2")
}
