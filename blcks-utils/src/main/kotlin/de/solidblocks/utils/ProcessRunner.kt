package de.solidblocks.utils

import java.io.File
import java.io.InputStream
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Runs external commands; swap in a fake to unit-test callers without shelling out. */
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

/**
 * Raised when [isCancelled] answered true while the process was still running, so a caller can
 * tell a run that was called off from one that failed or ran out of time.
 */
class ProcessCancelledException(
    command: List<String>,
) : RuntimeException("`${command.joinToString(" ")}` was cancelled")

/**
 * Runs [command] and hands back what it wrote and the code it left with.
 *
 * [isCancelled] is read while the process runs, so a caller that is asked to stop does not have to
 * wait out [timeoutSeconds]: a provisioning run holds an `ansible-playbook` for minutes, and the
 * job driving it is drained in seconds. A cancelled process is killed and
 * [ProcessCancelledException] raised.
 */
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

    // Kills the children with the process: they inherited its stdout and stderr, so one left
    // running holds the pipes open and the pumps below would wait for it rather than for the
    // process that was killed. `ansible-playbook` is a python process with an ssh child per host.
    fun destroyTree() {
        process.descendants().forEach { it.destroyForcibly() }
        process.destroyForcibly()
        outPump.join()
        errPump.join()
    }

    // Polled rather than waited out in one call, so cancellation is noticed while the process
    // runs. The deadline is the same one a single waitFor would have honoured.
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

/** How often a running process is looked at, which is how fast a cancellation is noticed. */
private const val POLL_INTERVAL_MILLIS = 100L
