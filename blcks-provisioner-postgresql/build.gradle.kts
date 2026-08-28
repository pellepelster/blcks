plugins {
    `java-library`
    id("de.solidblocks.kotlin-conventions")
    id("de.solidblocks.testcontainers-conventions")
}

dependencies {
    implementation(project(":blcks-api"))
    // api: SecretLookup and the server lookup appear in PostgresqlInstance's public constructor
    api(project(":blcks-core"))
    implementation(project(":blcks-ssh"))
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
    implementation("org.postgresql:postgresql")
    implementation("org.springframework:spring-context:6.2.11")

    // the provisioners talk to a real cluster; the test starts one instead of faking jdbc
    testImplementation(testFixtures(project(":blcks-api")))
    testImplementation("org.testcontainers:testcontainers")
    testImplementation("org.testcontainers:junit-jupiter")
}
