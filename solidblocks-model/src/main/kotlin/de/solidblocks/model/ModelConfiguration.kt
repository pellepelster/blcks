package de.solidblocks.model

import org.jooq.conf.RenderNameCase
import org.jooq.impl.DefaultConfiguration
import org.springframework.boot.autoconfigure.jooq.DefaultConfigurationCustomizer
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.ComponentScan
import org.springframework.context.annotation.Configuration

/**
 * Spring entry point for the persistence layer: component-scans the repositories
 * and registers the jOOQ render workaround. The jOOQ sources are generated
 * against H2 (upper-case identifiers) but run against Postgres (lower-case), so
 * names are rendered in lower case to keep the generated references matching.
 */
@Configuration
@ComponentScan(basePackageClasses = [ModelConfiguration::class])
@EnableConfigurationProperties(SolidblocksBaseConfiguration::class)
class ModelConfiguration {
    @Bean
    fun renderLowerCaseCustomizer() =
        DefaultConfigurationCustomizer { configuration: DefaultConfiguration ->
            configuration.settings().withRenderNameCase(RenderNameCase.LOWER)
        }
}
