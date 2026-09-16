plugins {
    `java-library`
    id("de.solidblocks.kotlin-conventions")
    // the api/wire model is @Serializable; without the plugin the annotations compile but
    // no serializer is generated and every response fails to deserialize at runtime
    kotlin("plugin.serialization")
}

dependencies {
    implementation("io.ktor:ktor-client-content-negotiation:3.1.2")
    implementation("io.ktor:ktor-serialization-kotlinx-json:3.1.2")
    implementation("io.ktor:ktor-client-java:3.1.2")
    implementation("io.ktor:ktor-client-logging:3.1.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
    // the read cache; `api`, because its ticker is a parameter of HetznerApiCache
    api(libs.caffeine)

    // a mock transport, so the cache is tested without a token or a request to hetzner
    testImplementation("io.ktor:ktor-client-mock:3.1.2")
}
