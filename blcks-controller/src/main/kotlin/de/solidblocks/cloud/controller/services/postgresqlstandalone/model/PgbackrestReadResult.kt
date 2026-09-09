package de.solidblocks.cloud.controller.services.postgresqlstandalone.model

/**
 * What asking a deployment for its pgBackRest repository came to.
 *
 * Three outcomes and no exception, because the reader is a request of the console and the two
 * failures mean different things to it: a machine that is not there yet is a rollout in progress,
 * and a machine that does not answer is a fault. A returned value is also cached, so a rollout
 * costs one ssh attempt per cache entry rather than one per render; see
 * `PgbackrestInfo.read`.
 */
sealed interface PgbackrestReadResult {
    /** pgBackRest answered. Whether it could read the repository is [PgbackrestStanza.status]. */
    data class Repository(
        val stanza: PgbackrestStanza,
    ) : PgbackrestReadResult

    /** There is no machine to ask yet: the deployment has no server, or no ssh access is reported. */
    data object NoMachine : PgbackrestReadResult

    /**
     * The machine or pgBackRest did not answer: ssh failed, the command failed, or its output did
     * not parse.
     *
     * [reason] is for the controller log and never for the api: it carries ssh and pgBackRest
     * wording, which a tenant cannot act on.
     */
    data class NotAnswered(
        val reason: String,
    ) : PgbackrestReadResult
}
