import org.gradle.api.tasks.testing.Test

// Shared Testcontainers wiring for modules whose tests spin up Docker containers.
// Testcontainers' docker-java client defaults to an old API version (1.32) that
// recent Docker daemons reject. Setting DOCKER_HOST forces the environment-based
// strategy, and the `api.version` system property (which docker-java reads) pins
// a version both client and daemon support.
tasks.withType<Test>().configureEach {
	if (System.getenv("DOCKER_HOST") == null) {
		environment("DOCKER_HOST", "unix:///var/run/docker.sock")
	}
	systemProperty("api.version", "1.44")
}
