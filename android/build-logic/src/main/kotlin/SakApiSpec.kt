import org.gradle.api.Project
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.testing.Test

// the apps that use blcks already
private val BLCKS_APPS = setOf("grocery")

// the api of the module for the tests, the one of blcks for its apps, else api/openapi.json: the fake backend refuses a request the
// api does not have (ApiSpec of testing), so a new spec runs the tests again
fun Test.apiSpec(project: Project) {
    val path = if (project.name in BLCKS_APPS) "../openapi.json" else "api/openapi.json"
    val spec = project.rootProject.layout.projectDirectory.file(path)
    inputs.file(spec).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("openapi")
    systemProperty("sak.openapi", spec.asFile.absolutePath)
}
