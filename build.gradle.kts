// Root project for the solidblocks multi-project build.
// Backend (Spring Boot) and frontend (Angular) are configured in their own modules.

plugins {
    id("de.solidblocks.spotless-conventions")
}

// Spotless applies the `base` plugin, which already registers `build`; extend it
// to also build the backend and frontend.
tasks.named("build") {
    description = "Builds both the backend and the frontend."
    dependsOn(":solidblocks-controller:build", ":solidblocks-frontend:build")
}
