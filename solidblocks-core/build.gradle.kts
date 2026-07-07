plugins {
    `java-library`
    id("de.solidblocks.kotlin-conventions")
}

dependencies {
    api(platform("org.springframework.boot:spring-boot-dependencies:3.5.6"))
    api("org.springframework.boot:spring-boot")
    api("de.solidblocks:api:0.0.0")
    api(project(":solidblocks-cloud-api"))
    api(project(":solidblocks-model"))

    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
}
