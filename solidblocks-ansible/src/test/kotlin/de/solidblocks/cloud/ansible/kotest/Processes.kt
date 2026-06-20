package de.solidblocks.cloud.ansible.kotest

import java.io.File
import java.io.InputStream
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

data class ProcessResult(
    val exitCode: Int,
    val stdout: String,
    val stderr: String,
)

fun runProcess(
    command: List<String>,
    directory: File? = null,
    environment: Map<String, String> = emptyMap(),
    timeoutSeconds: Long = 600,
    log: (String) -> Unit = ::println,
): ProcessResult {
    val process =
        ProcessBuilder(command)
            .also { builder ->
                directory?.let { builder.directory(it) }
                builder.environment().putAll(environment)
            }.start()

    val stdout = StringBuilder()
    val stderr = StringBuilder()
    val lock = Any()

    fun pump(
        stream: InputStream,
        sink: StringBuilder,
    ) = thread(isDaemon = true) {
        stream.bufferedReader().forEachLine { line ->
            synchronized(lock) {
                sink.appendLine(line)
                log(line)
            }
        }
    }

    val outPump = pump(process.inputStream, stdout)
    val errPump = pump(process.errorStream, stderr)

    if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
        process.destroyForcibly()
        outPump.join()
        errPump.join()
        error("`${command.joinToString(" ")}` timed out after ${timeoutSeconds}s")
    }
    outPump.join()
    errPump.join()

    return ProcessResult(process.exitValue(), stdout.toString(), stderr.toString())
}
