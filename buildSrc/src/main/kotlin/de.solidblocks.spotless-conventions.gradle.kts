// Formatting for every Gradle project: Kotlin sources and the `*.gradle.kts`
// build scripts, both via ktlint (style/indent driven by the root `.editorconfig`).
// Spotless wires `spotlessCheck` into `check`, so `./gradlew check` verifies
// formatting; `./gradlew spotlessApply` (or `mise run format`) fixes it.
plugins {
	id("com.diffplug.spotless")
}

// Spotless resolves the ktlint CLI from a repository; the Node/root projects that
// apply this convention don't otherwise declare one.
repositories {
	mavenCentral()
}

spotless {
	kotlin {
		target("src/**/*.kt")
		ktlint("1.5.0")
	}
	kotlinGradle {
		target("*.gradle.kts")
		ktlint("1.5.0")
	}
}
