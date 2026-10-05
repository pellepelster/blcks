package de.solidblocks.cloud.controller.tenant.register

import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Configuration

@Configuration
@EnableConfigurationProperties(RegistrationProperties::class)
class RegistrationConfiguration
