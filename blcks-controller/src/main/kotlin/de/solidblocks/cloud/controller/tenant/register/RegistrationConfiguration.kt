package de.solidblocks.cloud.controller.tenant.register

import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Configuration

/**
 * Binds [RegistrationProperties]. The application's `@ConfigurationPropertiesScan` covers
 * `de.solidblocks.cloud.backend` alone, so a properties class outside it is enabled by hand - the
 * same way `SolidblocksAwsConfiguration` is.
 */
@Configuration
@EnableConfigurationProperties(RegistrationProperties::class)
class RegistrationConfiguration
