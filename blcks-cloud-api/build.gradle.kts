plugins {
    `java-test-fixtures`
    id("de.solidblocks.kotlin-conventions")
}

dependencies {
    api("de.solidblocks:api:0.0.0")

    testFixturesImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
}
