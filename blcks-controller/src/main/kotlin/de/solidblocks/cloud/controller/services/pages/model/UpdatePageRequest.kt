package de.solidblocks.cloud.controller.services.pages.model

import java.util.UUID

data class PageDomainRequest(
    val domain: UUID,
    val environment: UUID,
)

data class UpdatePageRequest(
    val domains: List<PageDomainRequest>,
)
