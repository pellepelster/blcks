import org.gradle.api.Project
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.testing.Test

// api/openapi.json for the tests: the fake backend refuses a request the
// api does not have (ApiSpec of testing), so a new spec runs the tests again
fun Test.apiSpec(project: Project) {
    val spec = project.rootProject.layout.projectDirectory.file("api/openapi.json")
    inputs.file(spec).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("openapi")
    systemProperty("sak.openapi", spec.asFile.absolutePath)
}
