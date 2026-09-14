import org.gradle.api.file.DirectoryProperty
import org.gradle.api.services.BuildService
import org.gradle.api.services.BuildServiceParameters
import org.gradle.process.ExecOperations
import java.io.ByteArrayOutputStream
import java.nio.charset.Charset
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject

/**
 * Reads secrets from a `pass` store, once per path for the whole build.
 *
 * An environment variable wins over the store, so CI can inject a secret without a store or a GPG key.
 */
abstract class PassSecrets : BuildService<PassSecrets.Params> {
    interface Params : BuildServiceParameters {
        /** The pass store to read from, handed to `pass` as `PASSWORD_STORE_DIR`. */
        val storeDir: DirectoryProperty
    }

    @get:Inject
    abstract val execOperations: ExecOperations

    private val secrets = ConcurrentHashMap<String, String>()

    /**
     * The secret at [path] in the store, or the value of [environment] when that variable is set.
     * [environment] defaults to [path] in upper case with every character that is not a letter or
     * digit replaced by `_`: `aws/pelle/blcks-dev/admin/access_key` -> `AWS_PELLE_BLCKS_DEV_ADMIN_ACCESS_KEY`.
     */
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
