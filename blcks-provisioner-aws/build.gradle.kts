plugins {
    `java-library`
    id("de.solidblocks.kotlin-conventions")
}

dependencies {
    implementation(project(":blcks-api"))
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
    implementation("aws.sdk.kotlin:s3:1.5.26")
    implementation("aws.sdk.kotlin:iam:1.5.26")
    // policies are compared as parsed json, so formatting alone is not a change; only the
    // element model is used, so the serialization compiler plugin is not needed here
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json-jvm:1.7.3")

    // the real-API provisioner tests drive AWS through the shared test harness,
    // which tags and cleans up everything it creates
    testImplementation(project(":blcks-infra-test"))
    testImplementation(testFixtures(project(":blcks-api")))
}
