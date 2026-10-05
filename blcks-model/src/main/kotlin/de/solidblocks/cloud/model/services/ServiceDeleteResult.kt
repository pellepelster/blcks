package de.solidblocks.cloud.model.services

sealed interface ServiceDeleteResult {
    data object Deleted : ServiceDeleteResult

    data object NotFound : ServiceDeleteResult

    data object Deployed : ServiceDeleteResult

    data object Undeploying : ServiceDeleteResult

    data object ServerDeleting : ServiceDeleteResult

    data object Linked : ServiceDeleteResult
}
