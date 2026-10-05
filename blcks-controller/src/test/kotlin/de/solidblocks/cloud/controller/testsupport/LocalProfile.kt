package de.solidblocks.cloud.controller.testsupport

import org.springframework.boot.env.YamlPropertySourceLoader
import org.springframework.core.io.ClassPathResource

object LocalProfile {
    private val properties =
        YamlPropertySourceLoader().load("application-local", ClassPathResource("application-local.yml")).first()

    operator fun get(name: String) = properties.getProperty(name)?.toString() ?: error("$name is not set in application-local.yml")
}
