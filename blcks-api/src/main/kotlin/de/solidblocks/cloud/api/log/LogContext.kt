package de.solidblocks.cloud.api.log

interface LogContext {
    val indent: Int

    fun indent(): LogContext

    fun info(message: String)

    fun warning(message: String)

    fun debug(message: String)

    fun error(message: String)

    fun bold(message: String): String

    fun dim(message: String): String
}
