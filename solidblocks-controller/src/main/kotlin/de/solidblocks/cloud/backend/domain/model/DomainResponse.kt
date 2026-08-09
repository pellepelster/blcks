package de.solidblocks.cloud.backend.domain.model

import java.time.Instant

data class DomainResponse(
    val id: String,
    val name: String,
    val created: Instant,
)
