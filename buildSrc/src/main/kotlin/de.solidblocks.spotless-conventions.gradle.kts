// Spotless wires `spotlessCheck` into `check`, so `check` verifies formatting; `spotlessApply` fixes it.
plugins {
	id("com.diffplug.spotless")
}

repositories {
	mavenCentral()
}

val rootEditorConfig = rootProject.file(".editorconfig").absolutePath

spotless {
	kotlin {
		target("src/**/*.kt")
		ktlint("1.5.0").setEditorConfigPath(rootEditorConfig)
	}
	kotlinGradle {
		target("*.gradle.kts")
		ktlint("1.5.0").setEditorConfigPath(rootEditorConfig)
	}
}
