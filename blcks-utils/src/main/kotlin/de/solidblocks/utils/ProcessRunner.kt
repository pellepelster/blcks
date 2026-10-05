package de.solidblocks.utils

import java.io.File
import java.io.InputStream
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

fun interface CommandExecutor {
    fun execute(
        command: List<String>,
        directory: File?,
        timeoutSeconds: Long,
    ): ProcessResult
}

class ProcessCommandExecutor : CommandExecutor {
    override fun execute(
        command: List<String>,
        directory: File?,
        timeoutSeconds: Long,
    ): ProcessResult = runProcess(command, directory, timeoutSeconds = timeoutSeconds, log = {})
}

class ProcessCancelledException(
    command: List<String>,
) : RuntimeException("`${command.joinToString(" ")}` was cancelled")

fun runProcess(
    command: List<String>,
    directory: File? = null,
    environment: Map<String, String> = emptyMap(),
    timeoutSeconds: Long = 600,
    isCancelled: () -> Boolean = { false },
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

    fun destroyTree() {
        process.descendants().forEach { it.destroyForcibly() }
        process.destroyForcibly()
        outPump.join()
        errPump.join()
    }

    val deadline = Instant.now().plusSeconds(timeoutSeconds)
    while (!process.waitFor(POLL_INTERVAL_MILLIS, TimeUnit.MILLISECONDS)) {
        if (isCancelled()) {
            destroyTree()
            throw ProcessCancelledException(command)
        }

        if (Instant.now().isAfter(deadline)) {
            destroyTree()
            error("`${command.joinToString(" ")}` timed out after ${timeoutSeconds}s")
        }
    }
    outPump.join()
    errPump.join()

    return ProcessResult(process.exitValue(), stdout.toString(), stderr.toString())
}

private const val POLL_INTERVAL_MILLIS = 100L
