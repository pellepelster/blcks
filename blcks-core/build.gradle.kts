plugins {
    `java-library`
    id("de.solidblocks.kotlin-conventions")
}

dependencies {
    api(platform("org.springframework.boot:spring-boot-dependencies:3.5.6"))
    api("org.springframework.boot:spring-boot")
    api("de.solidblocks:api:0.0.0")
    api(project(":blcks-cloud-api"))
    api(project(":blcks-model"))
    api(project(":blcks-storage"))

    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    // ArtifactServiceTest drives the real repository against the local `test` database
    testImplementation(testFixtures(project(":blcks-model")))
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testRuntimeOnly("org.postgresql:postgresql")
}
