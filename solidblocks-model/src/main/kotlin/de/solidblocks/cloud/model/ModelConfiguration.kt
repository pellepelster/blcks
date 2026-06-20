package de.solidblocks.cloud.model

import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.ComponentScan
import org.springframework.context.annotation.Configuration

/**
 * Spring entry point for the persistence layer: component-scans the repositories.
 * The jOOQ sources are generated against a real Postgres (matching the runtime
 * database), so identifier casing already lines up and no render workaround is
 * needed.
 */
@Configuration
@ComponentScan(basePackageClasses = [ModelConfiguration::class])
@EnableConfigurationProperties(SolidblocksBaseConfiguration::class)
class ModelConfiguration
