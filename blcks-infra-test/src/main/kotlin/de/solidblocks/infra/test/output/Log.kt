package de.solidblocks.infra.test.output

import java.text.DecimalFormat
import kotlin.time.Duration

/**
 * Console output for a test run: one line per event on stderr, tagged with its level, where it
 * came from and how long the run had been going. This is what makes a failing integration test
 * readable, so it deliberately prints rather than going through a logging framework.
 */
private val durationFormatter = DecimalFormat("000.000")

private enum class Color(
    val code: Int,
) {
    RED(31),
    GREEN(32),
    YELLOW(33),
    BRIGHT_BLUE(94),
}

private fun colored(
    text: String,
    color: Color,
) = "\u001b[${color.code}m$text\u001b[39m"

enum class LogSource {
    STDOUT,
    STDERR,
    CLOUDINIT,
}

enum class LogLevel {
    INFO,
    ERROR,
    WARNING,
    DEBUG,
}

private val logLevelMaxLength = LogLevel.entries.maxOf { it.name.length }

fun logInfo(
    message: String,
    source: LogSource? = null,
    duration: Duration? = null,
) = log(message, LogLevel.INFO, source, duration)

fun logError(
    message: String,
    source: LogSource? = null,
    duration: Duration? = null,
) = log(message, LogLevel.ERROR, source, duration)

fun logWarning(
    message: String,
    source: LogSource? = null,
    duration: Duration? = null,
) = log(message, LogLevel.WARNING, source, duration)

fun logDebug(
    message: String,
    source: LogSource? = null,
    duration: Duration? = null,
) = log(message, LogLevel.DEBUG, source, duration)

fun log(
    message: String,
    level: LogLevel,
    source: LogSource? = null,
    duration: Duration? = null,
) {
    val color =
        when (level) {
            LogLevel.INFO -> null
            LogLevel.DEBUG -> Color.BRIGHT_BLUE
            LogLevel.ERROR -> Color.RED
            LogLevel.WARNING -> Color.YELLOW
        }

    val parts =
        listOfNotNull(
            source?.let { "[$it]" },
            duration?.let { "[${durationFormatter.format(it.inWholeMilliseconds / 1000f)}s]" },
            color?.let { colored(message, it) } ?: message,
        )

    System.err.println("[${level.name.padStart(logLevelMaxLength)}] ${parts.joinToString(" ")}")
}
