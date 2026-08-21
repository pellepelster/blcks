package de.solidblocks.cloud.controller.provisioner

import de.solidblocks.cloud.api.ResourceLookupProvider
import de.solidblocks.cloud.api.ResourceProvisioner
import de.solidblocks.cloud.provisioner.ProvisionersRegistry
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
    fun provisionerFactory(
        lookupProviders: List<ResourceLookupProvider<*, *>>,
        provisioners: List<ResourceProvisioner<*, *, *>>,
    ) = ProvisionerFactory(lookupProviders, provisioners)
}
