package de.solidblocks.cloud.controller.provisioner

import de.solidblocks.base.SolidblocksApiAddresses
import de.solidblocks.cloud.api.ResourceLookupProvider
import de.solidblocks.cloud.api.ResourceProvisioner
import de.solidblocks.cloud.backend.deployment.DeploymentService
import de.solidblocks.cloud.controller.providers.aws.SolidblocksAwsConfiguration
import de.solidblocks.cloud.provisioner.ProvisionersRegistry
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Lazy

@Configuration
@EnableConfigurationProperties(SolidblocksAwsConfiguration::class)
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
        apiAddresses: SolidblocksApiAddresses,
        @Lazy deploymentService: DeploymentService,
    ) = ProvisionerFactory(
        lookupProviders,
        provisioners,
        apiAddresses.ansibleEventsUrl,
        deploymentService::lastProvisionerRunSuccessful,
    )
}
