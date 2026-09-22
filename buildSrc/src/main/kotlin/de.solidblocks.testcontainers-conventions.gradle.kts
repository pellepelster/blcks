import org.gradle.api.tasks.testing.Test

tasks.withType<Test>().configureEach {
	if (System.getenv("DOCKER_HOST") == null) {
		environment("DOCKER_HOST", "unix:///var/run/docker.sock")
	}
	systemProperty("api.version", "1.44")
}
