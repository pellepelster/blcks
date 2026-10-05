import org.gradle.api.file.DirectoryProperty
import org.gradle.api.services.BuildService
import org.gradle.api.services.BuildServiceParameters
import org.gradle.process.ExecOperations
import java.io.ByteArrayOutputStream
import java.nio.charset.Charset
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject

abstract class PassSecrets : BuildService<PassSecrets.Params> {
    interface Params : BuildServiceParameters {
        val storeDir: DirectoryProperty
    }

    @get:Inject
    abstract val execOperations: ExecOperations

    private val secrets = ConcurrentHashMap<String, String>()

    fun secret(
        path: String,
        environment: String? = null,
    ): String = secrets.computeIfAbsent(path) { read(it, environment ?: environmentVariable(it)) }

    private fun environmentVariable(path: String) = path.uppercase().replace(Regex("[^A-Z0-9]"), "_")

    private fun read(
        path: String,
        environmentVariable: String,
    ): String {
        System.getenv(environmentVariable)?.let {
            println("using environment variable '$environmentVariable' instead of pass secret from '$path'")
            return it
        }

        val storeDir = parameters.storeDir.get().asFile
        println("retrieving pass secret from '$path' in store '$storeDir'")

        val output = ByteArrayOutputStream()
        execOperations.exec {
            commandLine("pass", path)
            environment("PASSWORD_STORE_DIR", storeDir.absolutePath)
            standardOutput = output
        }

        return String(output.toByteArray(), Charset.defaultCharset()).trim()
    }
}
