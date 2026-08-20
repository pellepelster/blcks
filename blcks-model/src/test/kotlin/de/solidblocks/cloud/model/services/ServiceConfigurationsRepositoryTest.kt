package de.solidblocks.cloud.model.services

import de.solidblocks.cloud.model.ModelTestConfiguration
import de.solidblocks.cloud.model.extension.ModelTestbed
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest

@SpringBootTest(classes = [ModelTestConfiguration::class])
@ExtendWith(ModelTestbedExtension::class)
class ServiceConfigurationsRepositoryTest
    @Autowired
    constructor(
        private val repository: ServiceConfigurationsRepository,
    ) {
        @Test
        fun `read returns the document written at a version`(modelTestbed: ModelTestbed) {
            val service = modelTestbed.serviceFixture().service.id
            repository.write(service, 1, mapOf("foo" to "bar"))

            repository.read(service, 1) shouldBe mapOf("foo" to "bar")
        }

        @Test
        fun `read without a version returns the newest document`(modelTestbed: ModelTestbed) {
            val service = modelTestbed.serviceFixture().service.id
            repository.write(service, 1, mapOf("foo" to "bar"))
            repository.write(service, 2, mapOf("foo" to "yolo"))

            repository.read(service) shouldBe mapOf("foo" to "yolo")
        }

        @Test
        fun `read is an exact match, not an as-of walk`(modelTestbed: ModelTestbed) {
            val service = modelTestbed.serviceFixture().service.id
            repository.write(service, 1, mapOf("foo" to "bar"))

            repository.read(service, 7).shouldBeNull()
        }

        @Test
        fun `nested structures survive the jsonb round trip`(modelTestbed: ModelTestbed) {
            val service = modelTestbed.serviceFixture().service.id
            val document =
                mapOf(
                    "text" to "value",
                    "number" to 42,
                    "flag" to true,
                    "nested" to mapOf("list" to listOf("a", "b")),
                )

            repository.write(service, 1, document)

            repository.read(service, 1) shouldBe document
        }

        @Test
        fun `listVersions returns a service's versions oldest first`(modelTestbed: ModelTestbed) {
            val service = modelTestbed.serviceFixture().service.id
            val other = modelTestbed.serviceFixture().service.id
            repository.write(service, 1, mapOf("a" to "1"))
            repository.write(service, 2, mapOf("a" to "2"))

            // version 0 comes from the fixture service's creation
            repository.listVersions(service).map { it.version } shouldBe listOf(0, 1, 2)
            repository.listVersions(other).map { it.version } shouldBe listOf(0)
        }

        @Test
        fun `an unknown service has no versions and no document`(modelTestbed: ModelTestbed) {
            val service = modelTestbed.serviceFixture().service.id

            repository
                .listVersions(
                    de.solidblocks.base.entities
                        .ServiceId(java.util.UUID.randomUUID()),
                ).shouldBeEmpty()
            repository
                .read(
                    de.solidblocks.base.entities
                        .ServiceId(java.util.UUID.randomUUID()),
                ).shouldBeNull()
            repository.read(service, 0) shouldBe emptyMap()
        }
    }
