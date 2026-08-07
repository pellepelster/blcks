package de.solidblocks.cloud.backend

import de.solidblocks.caddy.CaddyConfiguration
import de.solidblocks.cloud.model.ModelConfiguration
import de.solidblocks.core.CoreConfiguration
import de.solidblocks.keycloak.KeycloakConfig
import de.solidblocks.provider.ansible.AnsibleProviderConfiguration
import de.solidblocks.provider.libvirt.LibvirtConfiguration
import de.solidblocks.s3.S3Configuration
import org.springframework.boot.context.properties.ConfigurationPropertiesScan
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Import

@Configuration
@Import(
    LibvirtConfiguration::class,
    AnsibleProviderConfiguration::class,
    ModelConfiguration::class,
    CoreConfiguration::class,
    KeycloakConfig::class,
    S3Configuration::class,
    CaddyConfiguration::class,
)
@EnableConfigurationProperties
@ConfigurationPropertiesScan(basePackageClasses = [SolidblocksApplicationConfiguration::class])
class SolidblocksApplicationConfiguration
