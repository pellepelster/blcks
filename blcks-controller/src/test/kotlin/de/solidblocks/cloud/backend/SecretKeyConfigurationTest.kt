package de.solidblocks.cloud.backend

import de.solidblocks.base.SolidblocksBaseConfiguration
import de.solidblocks.base.SolidblocksBaseConfiguration.Companion.INSECURE_DEFAULT_SECRET_KEY
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import org.springframework.boot.context.properties.bind.BindException
import org.springframework.boot.context.properties.bind.Bindable
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.boot.context.properties.bind.PropertySourcesPlaceholdersResolver
import org.springframework.boot.context.properties.source.ConfigurationPropertySources
import org.springframework.boot.env.YamlPropertySourceLoader
import org.springframework.core.env.MutablePropertySources
import org.springframework.core.env.StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME
import org.springframework.core.env.SystemEnvironmentPropertySource
import org.springframework.core.io.ClassPathResource

class SecretKeyConfigurationTest {
    @Test
    fun `a deployed controller refuses the public default secret key`() {
        listOf(emptyArray(), arrayOf("dev")).forEach { profiles ->
            val exception = shouldThrow<BindException> { bind(emptyMap(), *profiles) }

            generateSequence<Throwable>(exception) { it.cause }.last().message shouldContain "must be non-default"
        }
    }

    @Test
    fun `a deployed controller binds the key versions the playbook sets`() {
        val configuration =
            bind(
                mapOf(
                    "SOLIDBLOCKS_SECRETKEYS_1" to INSECURE_DEFAULT_SECRET_KEY,
                    "SOLIDBLOCKS_SECRETKEYS_2" to "a-generated-key",
                ),
                "dev",
            )

        configuration.prod shouldBe true
        configuration.secretKeys shouldBe mapOf(1 to INSECURE_DEFAULT_SECRET_KEY, 2 to "a-generated-key")
        configuration.activeKeyVersion shouldBe 2
    }

    @Test
    fun `SOLIDBLOCKS_PROD turns the guard off`() {
        bind(mapOf("SOLIDBLOCKS_PROD" to "false")).prod shouldBe false
    }

    @Test
    fun `the local, test and openapi profiles keep the default secret key`() {
        listOf("local", "test", "openapi").forEach { profile ->
            val configuration = bind(emptyMap(), profile)

            configuration.prod shouldBe false
            configuration.activeKey shouldBe INSECURE_DEFAULT_SECRET_KEY
        }
    }

    private fun bind(
        environment: Map<String, Any>,
        vararg profiles: String,
    ): SolidblocksBaseConfiguration {
        val sources = MutablePropertySources()
        sources.addLast(SystemEnvironmentPropertySource(SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, environment))
        profiles.forEach { profile -> yaml("application-$profile.yml").forEach(sources::addLast) }
        yaml("application.yml").forEach(sources::addLast)

        return Binder(ConfigurationPropertySources.from(sources), PropertySourcesPlaceholdersResolver(sources))
            .bindOrCreate("solidblocks", Bindable.of(SolidblocksBaseConfiguration::class.java))
    }

    private fun yaml(name: String) = YamlPropertySourceLoader().load(name, ClassPathResource(name))
}
