package de.solidblocks.cloud.model

import de.solidblocks.base.SolidblocksBaseConfiguration
import org.springframework.boot.context.properties.ConfigurationPropertiesScan
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.ComponentScan
import org.springframework.context.annotation.Configuration

@Configuration
@ComponentScan(basePackageClasses = [ModelConfiguration::class])
@EnableConfigurationProperties(SolidblocksBaseConfiguration::class)
@ConfigurationPropertiesScan(basePackageClasses = [ModelConfiguration::class])
class ModelConfiguration
