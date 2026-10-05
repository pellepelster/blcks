package de.solidblocks.cloud.backend.cache

import de.solidblocks.base.SolidblocksCachesConfiguration
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest

@SpringBootTest(classes = [CacheConfiguration::class])
class CacheConfigurationBindingTest
    @Autowired
    constructor(
        private val caches: SolidblocksCachesConfiguration,
    ) {
        @Test
        fun `application yml configures every declared cache`() {
            caches.caches.keys shouldBe CacheConfiguration.DEFAULTS.keys
        }

        @Test
        fun `and configures them with the numbers the code defaults to`() {
            caches.caches shouldBe CacheConfiguration.DEFAULTS
        }
    }
