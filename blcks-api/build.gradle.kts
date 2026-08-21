plugins {
    `java-library`
    `java-test-fixtures`
    id("de.solidblocks.kotlin-conventions")
}

dependencies {
    implementation("org.jgrapht:jgrapht-core:1.5.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")

    testFixturesImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
}
