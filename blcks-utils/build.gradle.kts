plugins {
    `java-library`
    id("de.solidblocks.kotlin-conventions")
}

dependencies {
    // api: the log contexts implement the api module's LogContext
    api(project(":blcks-api"))
    api("org.jetbrains.kotlinx:kotlinx-serialization-json-jvm:1.7.3")
}
