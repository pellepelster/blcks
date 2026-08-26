package de.solidblocks.cloud.controller.provisioner

import de.solidblocks.base.SolidblocksAddressesConfiguration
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
// bound here rather than scanned: the region is what the aws provisioners a run builds are
// pointed at, so it is enabled where those are built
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
        addressesConfiguration: SolidblocksAddressesConfiguration,
        // lazy: DeploymentService reaches PagesService through the manager registry, and building
        // that whole chain just to answer a per-run question would tie bean construction in knots
        @Lazy deploymentService: DeploymentService,
    ) = ProvisionerFactory(
        lookupProviders,
        provisioners,
        addressesConfiguration.ansibleEventsUrl,
        deploymentService::lastProvisionerRunSuccessful,
    )
}
