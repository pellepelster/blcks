import org.gradle.api.services.BuildService
import org.gradle.api.services.BuildServiceParameters
import org.gradle.process.ExecOperations
import java.io.ByteArrayOutputStream
import java.nio.charset.Charset
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject

abstract class PassSecrets : BuildService<BuildServiceParameters.None> {
    @get:Inject
    abstract val execOperations: ExecOperations

    private val secrets = ConcurrentHashMap<String, String>()

    fun secret(
        path: String,
        environment: String? = null,
    ): String = secrets.computeIfAbsent(path) { read(it, environment ?: it.replace("/", "_").uppercase()) }

    private fun read(
        path: String,
        environmentVariable: String,
    ): String {
        System.getenv(environmentVariable)?.let {
            println("using environment variable '$environmentVariable' instead of pass secret from '$path'")
            return it
        }

        println("retrieving pass secret from '$path'")

        val output = ByteArrayOutputStream()
        execOperations.exec {
            commandLine("pass", path)
            standardOutput = output
        }

        return String(output.toByteArray(), Charset.defaultCharset()).trim()
    }
}
