// The base image every container image blcks builds itself is based on. It carries
// no code, so the module holds a Dockerfile and the task that builds it.

val baseImage = "blcks-base:latest"

// `dockerBuild` is deliberately not wired into `assemble`, like the other image
// builds in this repository: shelling out to `docker build` on every IDE build
// makes editing crawl. Image builds are always explicit, and always come from
// mise - `mise dev:base:build`.
tasks.register<Exec>("dockerBuild") {
    group = "docker"
    description = "Builds the blcks-base image."

    inputs.file("Dockerfile")

    commandLine(
        "docker",
        "build",
        "--tag",
        baseImage,
        projectDir.absolutePath,
    )
}
