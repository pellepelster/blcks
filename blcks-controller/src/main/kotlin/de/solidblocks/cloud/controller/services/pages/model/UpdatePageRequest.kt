package de.solidblocks.cloud.controller.services.pages.model

import java.util.UUID

/** One domain of the page, and the environment it is served in. */
data class PageDomainRequest(
    val domain: UUID,
    val environment: UUID,
)

/**
 * The custom domains serving the page, as the complete set: a domain assigned today and not in the
 * list is unassigned, and one listed against another environment moves there. The page name is set
 * on create and is not part of the update contract.
 */
data class UpdatePageRequest(
    val domains: List<PageDomainRequest>,
)
