package de.solidblocks.cloud.controller.services.postgresqlstandalone.model

sealed interface PgbackrestReadResult {
    data class Repository(
        val stanza: PgbackrestStanza,
    ) : PgbackrestReadResult

    data object NoMachine : PgbackrestReadResult

    data class NotAnswered(
        val reason: String,
    ) : PgbackrestReadResult
}
