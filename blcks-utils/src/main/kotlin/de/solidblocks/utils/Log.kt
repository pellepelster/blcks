package de.solidblocks.utils

import de.solidblocks.cloud.api.log.LogContext
import de.solidblocks.utils.Constants.durationFormatter
import java.text.DecimalFormat
import kotlin.time.Duration

object Constants {
    val durationFormatter = DecimalFormat("000.000")
}

public enum class LogSource {
    STDOUT,
    STDERR,
    CLOUDINIT,
}

public enum class LogLevel {
    INFO,
    ERROR,
    SUCCESS,
    WARNING,
    DEBUG,
}

val logLevelMaxLength = LogLevel.entries.maxOf { it.name.length }

fun logInfo(
    message: String,
    source: LogSource? = null,
    duration: Duration? = null,
    context: LogContext? = null,
) = log(message, LogLevel.INFO, source, duration, context)

fun logInfo(
    message: String,
    source: LogSource? = null,
    context: LogContext? = null,
) = log(message, LogLevel.INFO, source, null, context)

fun logError(
    message: String,
    source: LogSource? = null,
    duration: Duration? = null,
    context: LogContext? = null,
) = log(message, LogLevel.ERROR, source, duration, context)

fun logWarning(
    message: String,
    source: LogSource? = null,
    duration: Duration? = null,
    context: LogContext? = null,
) = log(message, LogLevel.WARNING, source, duration, context)

fun logDebug(
    message: String,
    source: LogSource? = null,
    duration: Duration? = null,
    context: LogContext? = null,
) = log(message, LogLevel.DEBUG, source, duration, context)

fun log(
    message: String,
    level: LogLevel,
    source: LogSource?,
    duration: Duration? = null,
    context: LogContext? = null,
) {
    val color: COLORS? =
        when (level) {
            LogLevel.INFO -> null
            LogLevel.DEBUG -> COLORS.BRIGHT_BLUE
            LogLevel.ERROR -> COLORS.RED
            LogLevel.SUCCESS -> COLORS.GREEN
            LogLevel.WARNING -> COLORS.YELLOW
        }

    val formattedMessage =
        if (color == null) {
            message
        } else {
            color(message, color)
        }

    val formattedSource =
        if (source == null) {
            null
        } else {
            "[$source]"
        }

    val formattedDuration =
        duration?.let { "[${durationFormatter.format(it.inWholeMilliseconds / 1000f)}s]" }

    val formattedParts =
        listOfNotNull(formattedSource, formattedDuration, formattedMessage).joinToString(" ")

    System.err.println(
        "[${level.name.padStart(logLevelMaxLength)}] ${"  ".repeat(context?.indent ?: 0)}$formattedParts",
    )
}
