plugins {
    `java-library`
    id("de.solidblocks.kotlin-conventions")
}

dependencies {
    implementation(project(":blcks-api"))
    // api: Hetzner model types (locations, server types, ...) appear in resource constructors
    api(project(":blcks-hetzner-cloud"))
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")

    // the real-API provisioner tests drive Hetzner through the shared test harness,
    // which labels and cleans up everything it creates
    testImplementation(project(":blcks-infra-test"))
    testImplementation(testFixtures(project(":blcks-api")))
    // the dns test fakes the server provisioner, whose lookups are suspend functions
    testImplementation("io.mockk:mockk:1.13.13")
}
