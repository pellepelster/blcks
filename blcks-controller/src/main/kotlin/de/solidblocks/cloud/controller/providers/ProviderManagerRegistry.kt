package de.solidblocks.cloud.controller.providers

import org.springframework.stereotype.Component

@Component
class ProviderManagerRegistry(
    val providers: List<ProviderManager>,
)
