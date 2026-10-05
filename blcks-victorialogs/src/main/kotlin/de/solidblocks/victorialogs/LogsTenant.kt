package de.solidblocks.victorialogs

import de.solidblocks.base.entities.LogsAccountId
import de.solidblocks.base.entities.LogsProjectId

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
