plugins {
    `java-library`
    id("de.solidblocks.kotlin-conventions")
}

dependencies {
    api(platform(libs.spring.boot.dependencies))
    api("org.springframework.boot:spring-boot")
    api(project(":blcks-api"))
    api(project(":blcks-model"))
    api(project(":blcks-storage"))

    // ArtifactServiceTest drives the real repository against the local `test` database
    testImplementation(testFixtures(project(":blcks-model")))
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testRuntimeOnly("org.postgresql:postgresql")
}
