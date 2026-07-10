plugins {
    `java-library`
    `java-test-fixtures`
    id("de.solidblocks.kotlin-conventions")
}

dependencies {
    // api: LibvirtWrapper's constructor exposes CommandExecutor to consumers (e.g. test fakes)
    api(project(":solidblocks-utils"))
    implementation(project(":solidblocks-cloud-api"))
    implementation(project(":solidblocks-core"))
    implementation("de.solidblocks:ssh:0.0.0")
    implementation("org.springframework:spring-context:6.2.11")

    // The cleanup extension (testFixtures) implements a JUnit 5 extension, so it needs the Jupiter API.
    testFixturesImplementation(platform("org.junit:junit-bom:5.11.4"))
    testFixturesImplementation("org.junit.jupiter:junit-jupiter-api")

    testImplementation(testFixtures(project(":solidblocks-cloud-api")))
    testImplementation(testFixtures(project(":solidblocks-model")))

    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
    testImplementation("org.springframework.boot:spring-boot-starter-test")
}
