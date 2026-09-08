package de.solidblocks.victorialogs

import de.solidblocks.base.entities.LogsAccountId
import de.solidblocks.base.entities.LogsProjectId

/**
 * A tenant of the log store, the `(AccountID, ProjectID)` pair VictoriaLogs files records under.
 * [ROOT] is the pair the store defaults to when a request names none - the trusted bucket only
 * the platform's own writers reach, which is why no tenant is ever assigned 0.
 */
data class LogsTenant(
    val accountId: Long,
    val projectId: Long,
) {
    constructor(accountId: LogsAccountId, projectId: LogsProjectId) : this(accountId.value, projectId.value)

    companion object {
        val ROOT = LogsTenant(0, 0)

        const val ACCOUNT_ID_HEADER = "AccountID"

        const val PROJECT_ID_HEADER = "ProjectID"
    }
}
