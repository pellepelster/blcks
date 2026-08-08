package de.solidblocks.cloud.backend.provisioner

import de.solidblocks.cloud.api.ResourceLookupProvider
import de.solidblocks.cloud.api.ResourceProvisioner
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration
class ProvisionerConfiguration {
    @Bean
    fun provisionersRegistry(
        lookupProviders: List<ResourceLookupProvider<*, *>>,
        provisioners: List<ResourceProvisioner<*, *, *>>,
    ) = ProvisionersRegistry(lookupProviders, provisioners)

    @Bean
    fun provisioner(registry: ProvisionersRegistry) = Provisioner(registry)
}
