package de.solidblocks.cloud.backend.deployment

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
        fun ofWord(word: String): LogLevel? = WORDS[word.trim().lowercase()]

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
                "debug1" to debug,
                "debug2" to debug,
                "debug3" to debug,
                "debug4" to debug,
                "debug5" to debug,
                "info" to info,
                "information" to info,
                "notice" to info,
                "log" to info,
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
