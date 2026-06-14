// Root project for the blcks multi-project build.
// Backend (Spring Boot) and frontend (Angular) are configured in their own modules.

tasks.register("build") {
	group = "build"
	description = "Builds both the backend and the frontend."
	dependsOn(":blcks-backend:build", ":blcks-frontend:build")
}
