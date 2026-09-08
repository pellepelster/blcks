plugins {
    `java-library`
    id("de.solidblocks.kotlin-conventions")
    // the api/wire model is @Serializable; without the plugin the annotations compile but
    // no serializer is generated and every response fails to deserialize at runtime
    kotlin("plugin.serialization")
}

dependencies {
    implementation(project(":blcks-ssh"))
    implementation(project(":blcks-utils"))
    implementation(project(":blcks-hetzner-cloud"))
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json-jvm:1.7.3")
    // this module IS test tooling, so the Jupiter API is a main-source dependency here
    implementation(platform("org.junit:junit-bom:5.12.2"))
    implementation("org.junit.jupiter:junit-jupiter-api")
    implementation("com.github.docker-java:docker-java:3.4.0")
    implementation("com.github.docker-java:docker-java-transport-zerodep:3.4.0")
    implementation("com.amazonaws:aws-java-sdk-s3:1.12.455")
    // the aws provisioner tests leave IAM users behind when they fail; the context deletes them
    implementation("com.amazonaws:aws-java-sdk-iam:1.12.455")

    api("io.kotest:kotest-assertions-core:5.9.1")
}
