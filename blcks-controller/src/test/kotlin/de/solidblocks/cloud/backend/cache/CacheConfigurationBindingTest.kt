package de.solidblocks.cloud.backend.cache

import de.solidblocks.base.SolidblocksCachesConfiguration
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest

/**
 * That `solidblocks.caches` in application.yml reaches the caches. The key path is the thing under
 * test: a misspelt prefix binds nothing and says nothing, and every cache would quietly keep the
 * code default.
 */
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

        /**
         * The numbers stand in two places - beside the reason for them in the code, and where an
         * installation reads and changes them - so they have to say the same thing. A change to
         * one of them belongs in both.
         */
        @Test
        fun `and configures them with the numbers the code defaults to`() {
            caches.caches shouldBe CacheConfiguration.DEFAULTS
        }
    }
