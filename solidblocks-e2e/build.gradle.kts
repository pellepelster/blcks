plugins {
    id("de.solidblocks.kotlin-conventions")
}

dependencies {
    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testImplementation("com.microsoft.playwright:playwright:1.50.0")
    testImplementation("com.fasterxml.jackson.module:jackson-module-kotlin:2.18.2")
}

tasks.test {
    // The e2e suite drives a real browser against the running local stack, so it is
    // opt-in: the tests are @Tag("e2e") and only run when TEST_INCLUDE_E2E=1 lifts the
    // default exclusion. Always re-run; the result depends on live state.
    outputs.upToDateWhen { false }
}
