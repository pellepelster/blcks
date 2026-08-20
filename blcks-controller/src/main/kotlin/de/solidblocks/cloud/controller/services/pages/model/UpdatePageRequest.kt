package de.solidblocks.cloud.controller.services.pages.model

import java.util.UUID

/**
 * The custom domains serving the page. The list is the complete set: a domain that is
 * connected today and not in it is disconnected. The page name is immutable - it is set
 * on create only and not part of the update contract.
 */
data class UpdatePageRequest(
    val domains: List<UUID>,
)
