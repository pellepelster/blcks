package de.solidblocks.cloud.model

import de.solidblocks.base.SolidblocksAddressesConfiguration
import de.solidblocks.base.SolidblocksApiAddresses
import de.solidblocks.base.SolidblocksBaseConfiguration
import de.solidblocks.base.SolidblocksDeploymentsConfiguration
import de.solidblocks.base.SolidblocksDomainsConfiguration
import de.solidblocks.base.SolidblocksEnvironmentsConfiguration
import de.solidblocks.base.SolidblocksJobsConfiguration
import de.solidblocks.base.SolidblocksLimitsConfiguration
import de.solidblocks.base.SolidblocksServersConfiguration
import de.solidblocks.base.SolidblocksServicesConfiguration
import de.solidblocks.base.SolidblocksTakeoutConfiguration
import de.solidblocks.base.SolidblocksTenantsConfiguration
import org.springframework.boot.context.properties.ConfigurationPropertiesScan
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.ComponentScan
import org.springframework.context.annotation.Configuration

@Configuration
@ComponentScan(basePackageClasses = [ModelConfiguration::class])
@EnableConfigurationProperties(
    SolidblocksBaseConfiguration::class,
    SolidblocksAddressesConfiguration::class,
    SolidblocksTakeoutConfiguration::class,
    SolidblocksTenantsConfiguration::class,
    SolidblocksEnvironmentsConfiguration::class,
    SolidblocksServersConfiguration::class,
    SolidblocksDeploymentsConfiguration::class,
    SolidblocksDomainsConfiguration::class,
    SolidblocksServicesConfiguration::class,
    SolidblocksJobsConfiguration::class,
    SolidblocksLimitsConfiguration::class,
)
@ConfigurationPropertiesScan(basePackageClasses = [ModelConfiguration::class])
class ModelConfiguration {
    /**
     * Built here rather than bound: it derives from two configurations at once, and is not a
     * property source of its own.
     */
    @Bean
    fun solidblocksApiAddresses(
        baseConfiguration: SolidblocksBaseConfiguration,
        addressesConfiguration: SolidblocksAddressesConfiguration,
    ) = SolidblocksApiAddresses(baseConfiguration, addressesConfiguration)
}
