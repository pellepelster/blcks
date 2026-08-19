plugins {
    `java-library`
    id("de.solidblocks.kotlin-conventions")
}

dependencies {
    api(project(":blcks-base"))

    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
}
