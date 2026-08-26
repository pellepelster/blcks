package de.solidblocks.cloud.controller.testsupport

import org.springframework.boot.env.YamlPropertySourceLoader
import org.springframework.core.io.ClassPathResource

/**
 * What a locally run controller is configured with, read from the profile that configures one.
 * A test that drives the local stack has to use the same values `mise dev:backend:run` does; a
 * second copy of them here would only be a copy that can go stale.
 */
object LocalProfile {
    private val properties =
        YamlPropertySourceLoader().load("application-local", ClassPathResource("application-local.yml")).first()

    operator fun get(name: String) = properties.getProperty(name)?.toString() ?: error("$name is not set in application-local.yml")
}
