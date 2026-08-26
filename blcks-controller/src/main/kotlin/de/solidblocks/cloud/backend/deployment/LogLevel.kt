package de.solidblocks.cloud.backend.deployment

/**
 * The level of a log record, as a reader thinks of it. The vocabulary only: which words and
 * which syslog numbers stand for which level. Where to look for one is
 * [DeploymentLogsService]'s business, because it is the shipper's field names that say where.
 *
 * Entry names go over the API as-is, so they keep their lowercase casing.
 */
@Suppress("ktlint:standard:enum-entry-name-case")
enum class LogLevel {
    trace,
    debug,
    info,
    warn,
    error,
    fatal,
    ;

    companion object {
        /**
         * The word a writer chose, folded onto the six: every logging library spells the same
         * levels its own way, and a reader colouring a column cannot know them all.
         */
        fun ofWord(word: String): LogLevel? = WORDS[word.trim().lowercase()]

        /** The journal's syslog priority, 0 (emergency) to 7 (debug); anything else is none. */
        fun ofPriority(priority: Int): LogLevel? =
            when (priority) {
                in 0..2 -> fatal
                3 -> error
                4 -> warn
                5, 6 -> info
                7 -> debug
                else -> null
            }

        private val WORDS =
            mapOf(
                "trace" to trace,
                "finest" to trace,
                "verbose" to trace,
                "debug" to debug,
                "fine" to debug,
                "info" to info,
                "information" to info,
                "notice" to info,
                "warn" to warn,
                "warning" to warn,
                "error" to error,
                "err" to error,
                "severe" to error,
                "fatal" to fatal,
                "critical" to fatal,
                "crit" to fatal,
                "emerg" to fatal,
                "emergency" to fatal,
                "alert" to fatal,
                "panic" to fatal,
            )
    }
}
