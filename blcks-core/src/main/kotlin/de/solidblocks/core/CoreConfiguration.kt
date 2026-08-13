package de.solidblocks.core

import de.solidblocks.base.SolidblocksBaseConfiguration
import de.solidblocks.cloud.model.secrets.SecretsRepository
import de.solidblocks.core.lookup.SecretLookupProvider
import de.solidblocks.core.secret.SecretService
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.env.Environment

@Configuration
open class CoreConfiguration {
    @Bean
    open fun secretService(
        repository: SecretsRepository,
        baseConfiguration: SolidblocksBaseConfiguration,
        environment: Environment,
    ) = SecretService(repository, baseConfiguration, environment)

    @Bean
    open fun secretLookupProvider(secretService: SecretService) = SecretLookupProvider(secretService)
}
