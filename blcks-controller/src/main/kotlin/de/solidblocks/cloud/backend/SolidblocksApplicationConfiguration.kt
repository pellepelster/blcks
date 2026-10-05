package de.solidblocks.cloud.backend

import de.solidblocks.caddy.CaddyConfiguration
import de.solidblocks.cloud.backend.info.ControllerVersion
import de.solidblocks.cloud.model.ModelConfiguration
import de.solidblocks.core.CoreConfiguration
import de.solidblocks.keycloak.KeycloakConfig
import de.solidblocks.provisioner.ansible.AnsibleProviderConfiguration
import de.solidblocks.provisioner.libvirt.LibvirtConfiguration
import de.solidblocks.provisioner.postgresql.PostgresqlProvisionerConfiguration
import de.solidblocks.s3.S3Configuration
import de.solidblocks.victorialogs.VictoriaLogsConfiguration
import org.springframework.boot.context.properties.ConfigurationPropertiesScan
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import
import org.springframework.scheduling.annotation.EnableScheduling

@Configuration
@EnableScheduling
@Import(
    LibvirtConfiguration::class,
    AnsibleProviderConfiguration::class,
    PostgresqlProvisionerConfiguration::class,
    ModelConfiguration::class,
    CoreConfiguration::class,
    KeycloakConfig::class,
    S3Configuration::class,
    CaddyConfiguration::class,
    VictoriaLogsConfiguration::class,
)
@EnableConfigurationProperties
@ConfigurationPropertiesScan(basePackageClasses = [SolidblocksApplicationConfiguration::class])
class SolidblocksApplicationConfiguration {
    @Bean
    fun controllerVersion() = ControllerVersion.fromManifest()
}
