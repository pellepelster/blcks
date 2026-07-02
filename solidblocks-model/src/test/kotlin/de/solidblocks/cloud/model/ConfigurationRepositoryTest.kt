package de.solidblocks.cloud.model

import de.solidblocks.cloud.model.configuration.ConfigurationRepository
import de.solidblocks.cloud.model.db.tables.references.CONFIGURATION_VALUES
import de.solidblocks.cloud.model.entities.EntityId
import de.solidblocks.cloud.model.extension.ModelTestbedExtension
import io.kotest.assertions.assertSoftly
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.jooq.DSLContext
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.dao.DataAccessException
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@SpringBootTest(classes = [ModelTestConfiguration::class])
@ExtendWith(ModelTestbedExtension::class)
class ConfigurationRepositoryTest
    @Autowired
    constructor(
        private val repository: ConfigurationRepository,
        private val dsl: DSLContext,
    ) {
        @Test
        fun `a value set by name with no value is stored as null`() {
            val name = randomName()

            repository.latestValue(name) shouldBe null
            repository.hasValue(name) shouldBe false
            repository.latestVersion(name) shouldBe null

            repository.setValue(name)
            repository.latestValue(name) shouldBe null
            repository.hasValue(name) shouldBe true
            repository.latestVersion(name)?.version shouldBe 0
        }

        @Test
        fun `a value set by entity with no value is stored as null`() {
            val id = EntityId(UUID.randomUUID())

            repository.latestValue(id) shouldBe null
            repository.hasValue(id) shouldBe false
            repository.latestVersion(id) shouldBe null

            repository.setValue(id)
            repository.latestValue(id) shouldBe null
            repository.hasValue(id) shouldBe true
            repository.latestVersion(id)?.version shouldBe 0
        }

        @Test
        fun `a value set by entity and name with no value is stored as null`() {
            val name = randomName()
            val id = EntityId(UUID.randomUUID())

            repository.latestValue(name, id) shouldBe null
            repository.hasValue(name, id) shouldBe false
            repository.latestVersion(name, id) shouldBe null

            repository.setValue(name, id)
            repository.latestValue(name, id) shouldBe null
            repository.hasValue(name, id) shouldBe true
            repository.latestVersion(name, id)?.version shouldBe 0
        }

        @Test
        fun `a value by name stores and returns the value`() {
            val name = randomName()

            repository.latestValue(name) shouldBe null
            repository.hasValue(name) shouldBe false
            repository.latestVersion(name) shouldBe null

            repository.setValue(name, "aaa")
            repository.latestValue(name) shouldBe "aaa"
            repository.hasValue(name) shouldBe true
            repository.latestVersion(name)?.version shouldBe 0
        }

        @Test
        fun `a value by entity stores and returns the value`() {
            val id = EntityId(UUID.randomUUID())

            repository.latestValue(id) shouldBe null
            repository.hasValue(id) shouldBe false
            repository.latestVersion(id) shouldBe null

            repository.setValue(id, "aaa")
            repository.latestValue(id) shouldBe "aaa"
            repository.hasValue(id) shouldBe true
            repository.latestVersion(id)?.version shouldBe 0
        }

        @Test
        fun `a value by entity and name stores and returns the value`() {
            val name = randomName()
            val id = EntityId(UUID.randomUUID())

            repository.latestValue(name, id) shouldBe null
            repository.hasValue(name, id) shouldBe false
            repository.latestVersion(name, id) shouldBe null

            repository.setValue(name, id, "aaa")
            repository.latestValue(name, id) shouldBe "aaa"
            repository.hasValue(name, id) shouldBe true
            repository.latestVersion(name, id)?.version shouldBe 0
        }

        @Test
        fun `an entity scoped value is also visible when queried by entity and name`() {
            val name = randomName()
            val id = EntityId(UUID.randomUUID())

            repository.latestValue(name, id) shouldBe null
            repository.hasValue(name, id) shouldBe false
            repository.latestVersion(name, id) shouldBe null
            repository.latestValue(id) shouldBe null
            repository.hasValue(id) shouldBe false
            repository.latestVersion(id) shouldBe null

            repository.setValue(id)
            repository.latestVersion(id)?.version shouldBe 0
            repository.latestVersion(name, id)?.version shouldBe 0
        }

        @Test
        fun `string values by name and by entity are versioned independently`() {
            val id = EntityId(UUID.randomUUID())
            val name = randomName()
            val value = randomName()
            val newValue = randomName()

            repository.latestValue(name) shouldBe null
            repository.hasValue(name) shouldBe false
            repository.latestVersion(name) shouldBe null

            repository.latestValue(name, id) shouldBe null
            repository.hasValue(name, id) shouldBe false
            repository.latestVersion(name, id) shouldBe null

            repository.setValue(name, value)
            repository.latestValue(name) shouldBe value
            repository.hasValue(name) shouldBe true
            repository.latestVersion(name)?.version shouldBe 0

            repository.setValue(name, id, value)
            repository.latestValue(name, id) shouldBe value
            repository.hasValue(name, id) shouldBe true
            repository.latestVersion(name, id)?.version shouldBe 0

            repository.setValue(name, newValue)
            repository.latestValue(name) shouldBe newValue
            repository.hasValue(name) shouldBe true
            repository.latestVersion(name)?.version shouldBe 1

            repository.setValue(name, id, newValue)
            repository.latestValue(name, id) shouldBe newValue
            repository.hasValue(name, id) shouldBe true
            repository.latestVersion(name, id)?.version shouldBe 1
        }

        @Test
        fun `map values by name and by entity are versioned independently`() {
            val id = EntityId(UUID.randomUUID())
            val name = randomName()

            val mapName1 = randomName()
            val mapValue1 = randomName()
            val mapName2 = randomName()
            val mapValue2 = randomName()
            val mapName3 = randomName()
            val mapValue3 = randomName()

            repository.hasValue(name) shouldBe false
            repository.latestValue(name) shouldBe null
            repository.latestVersion(name) shouldBe null
            repository.hasValue(name, id) shouldBe false
            repository.latestValue(name, id) shouldBe null
            repository.latestVersion(name, id) shouldBe null

            repository.setValue(name, mapOf(mapName1 to mapValue1))
            repository.hasValue(name) shouldBe true
            repository.latestMap(name) shouldBe mapOf(mapName1 to mapValue1)
            repository.latestVersion(name)?.version shouldBe 0
            repository.hasValue(name, id) shouldBe false
            repository.latestMap(name, id) shouldBe null
            repository.latestVersion(name, id) shouldBe null

            repository.setValue(name, id, mapOf(mapName1 to mapValue1))
            repository.hasValue(name) shouldBe true
            repository.latestMap(name) shouldBe mapOf(mapName1 to mapValue1)
            repository.latestVersion(name)?.version shouldBe 0
            repository.hasValue(name, id) shouldBe true
            repository.latestMap(name, id) shouldBe mapOf(mapName1 to mapValue1)
            repository.latestVersion(name, id)?.version shouldBe 0

            repository.setValue(name, mapOf(mapName1 to mapValue1, mapName2 to mapValue2))
            repository.latestMap(name) shouldBe mapOf(mapName1 to mapValue1, mapName2 to mapValue2)
            repository.latestVersion(name)?.version shouldBe 1
            repository.latestVersion(name, id)?.version shouldBe 0
            repository.latestMap(name, id) shouldBe mapOf(mapName1 to mapValue1)

            repository.setValue(name, id, mapOf(mapName1 to mapValue1, mapName3 to mapValue3))
            repository.latestMap(name, id) shouldBe mapOf(mapName1 to mapValue1, mapName3 to mapValue3)
            repository.latestMap(name) shouldBe mapOf(mapName1 to mapValue1, mapName2 to mapValue2)
            repository.latestVersion(name, id)?.version shouldBe 1
            repository.latestVersion(name)?.version shouldBe 1
        }

        @Test
        fun `typed lists are stored, versioned and retrievable by version`() {
            val id = EntityId(UUID.randomUUID())
            val name = randomName()

            repository.setTypedValue(name, listOf(Object1("string1", 1, true), Object1("string2", 2, false)))

            assertSoftly(repository.typedList(name, Object1::class.java)!!) {
                it shouldHaveSize 2
                it shouldContain Object1("string1", 1, true)
                it shouldContain Object1("string2", 2, false)
            }

            repository.setTypedValue(name, id, listOf(Object1("string1", 1, true), Object1("string2", 2, false)))

            assertSoftly(repository.typedList(name, id, Object1::class.java)!!) {
                it shouldHaveSize 2
                it shouldContain Object1("string1", 1, true)
                it shouldContain Object1("string2", 2, false)
            }
            repository.latestVersion(id)?.version shouldBe 0

            repository.setTypedValue(name, id, listOf(Object1("string3", 3, true)))
            assertSoftly(repository.typedList(name, id, Object1::class.java)!!) {
                it shouldHaveSize 1
                it shouldContain Object1("string3", 3, true)
            }
            repository.latestVersion(id)?.version shouldBe 1

            assertSoftly(repository.typedList(name, id, Object1::class.java, 1)!!) {
                it shouldHaveSize 1
                it shouldContain Object1("string3", 3, true)
            }

            assertSoftly(repository.typedList(name, id, Object1::class.java, 0)!!) {
                it shouldHaveSize 2
                it shouldContain Object1("string1", 1, true)
                it shouldContain Object1("string2", 2, false)
            }
        }

        @Test
        fun `lists of maps by name and by entity are versioned independently`() {
            val id = EntityId(UUID.randomUUID())
            val name = randomName()

            val map1Name = randomName()
            val map1Value = randomName()

            val map2Name = randomName()
            val map2Value = randomName()

            val map3Name = randomName()
            val map3Value = randomName()

            repository.latestValue(name) shouldBe null
            repository.hasValue(name) shouldBe false
            repository.latestVersion(name) shouldBe null
            repository.latestValue(name, id) shouldBe null
            repository.hasValue(name, id) shouldBe false
            repository.latestVersion(name) shouldBe null

            repository.setValue(name, listOf(mapOf(map1Name to map1Value)))
            repository.mapList(name) shouldBe listOf(mapOf(map1Name to map1Value))
            repository.hasValue(name) shouldBe true
            repository.latestVersion(name)?.version shouldBe 0
            repository.hasValue(name, id) shouldBe false
            repository.latestVersion(name, id) shouldBe null
            repository.mapList(name, id) shouldBe null

            repository.setValue(name, id, listOf(mapOf(map1Name to map1Value)))
            repository.mapList(name, id) shouldBe listOf(mapOf(map1Name to map1Value))
            repository.hasValue(name, id) shouldBe true
            repository.latestVersion(name, id)?.version shouldBe 0
            repository.mapList(name) shouldBe listOf(mapOf(map1Name to map1Value))
            repository.hasValue(name) shouldBe true
            repository.latestVersion(name)?.version shouldBe 0

            repository.setValue(name, listOf(mapOf(map1Name to map1Value), mapOf(map2Name to map2Value)))
            repository.latestVersion(name)?.version shouldBe 1
            assertSoftly(repository.mapList(name)!!) {
                it shouldHaveSize 2
                it shouldContain mapOf(map1Name to map1Value)
                it shouldContain mapOf(map2Name to map2Value)
            }
            repository.mapList(name, id) shouldBe listOf(mapOf(map1Name to map1Value))
            repository.hasValue(name, id) shouldBe true
            repository.latestVersion(name, id)?.version shouldBe 0

            repository.setValue(name, id, listOf(mapOf(map1Name to map1Value), mapOf(map3Name to map3Value)))
            repository.latestVersion(name, id)?.version shouldBe 1
            assertSoftly(repository.mapList(name, id)!!) {
                it shouldHaveSize 2
                it shouldContain mapOf(map1Name to map1Value)
                it shouldContain mapOf(map3Name to map3Value)
            }
            repository.latestVersion(name)?.version shouldBe 1
            assertSoftly(repository.mapList(name)!!) {
                it shouldHaveSize 2
                it shouldContain mapOf(map1Name to map1Value)
                it shouldContain mapOf(map2Name to map2Value)
            }

            repository.latestVersion(id)?.version shouldBe 1
        }

        @Test
        fun `listVersions returns every stored version of an entity scoped named value oldest first`() {
            val id = EntityId(UUID.randomUUID())
            val name = randomName()

            repository.listVersions(name, id) shouldHaveSize 0

            repository.setValue(name, id, "v0")
            repository.setValue(name, id, "v1")
            repository.setValue(name, id, "v2")

            val versions = repository.listVersions(name, id)
            versions.map { it.version } shouldBe listOf(0, 1, 2)
        }

        @Test
        fun `version returns the entity configuration at a specific version number`() {
            val id = EntityId(UUID.randomUUID())

            repository.setValue(id, "v0")
            repository.setValue(id, "v1")

            repository.version(id, 0)?.version shouldBe 0
            repository.version(id, 1)?.version shouldBe 1
            repository.version(id, 99) shouldBe null
        }

        @Test
        fun `setValue with entity name and value stores an entity scoped value`() {
            val id = EntityId(UUID.randomUUID())
            val name = randomName()

            repository.setValue(id, name, "aaa")

            repository.latestValue(name, id) shouldBe "aaa"
            repository.hasValue(name, id) shouldBe true
            repository.latestVersion(name, id)?.version shouldBe 0
            // Not set globally (without the entity).
            repository.hasValue(name) shouldBe false
            repository.latestValue(name) shouldBe null
        }

        @Test
        fun `configurationValue returns the scalar value as of an older version`() {
            val id = EntityId(UUID.randomUUID())
            val name = randomName()

            repository.setValue(name, id, "v0")
            repository.setValue(name, id, "v1")

            repository.configurationValue(name, id, 0)?.value shouldBe "v0"
            repository.configurationValue(name, id, 1)?.value shouldBe "v1"
            repository.configurationValue(name, id)?.value shouldBe "v1"
        }

        @Test
        fun `mapList returns the list as of an older version`() {
            val id = EntityId(UUID.randomUUID())
            val name = randomName()

            val map1 = mapOf(randomName() to randomName())
            val map2 = mapOf(randomName() to randomName())

            repository.setValue(name, id, listOf(map1))
            repository.setValue(name, id, listOf(map1, map2))

            repository.mapList(name, id, 0) shouldBe listOf(map1)
            assertSoftly(repository.mapList(name, id, 1)!!) {
                it shouldHaveSize 2
                it shouldContain map1
                it shouldContain map2
            }
        }

        @Suppress("UNCHECKED_CAST")
        private fun Map<String, *>.child(key: String) = this[key] as Map<String, *>

        @Test
        fun `a three level nested map is stored and loaded by name`() {
            val name = randomName()
            // level 1: a, nested -> level 2: b, deep -> level 3: c
            val nested = mapOf("a" to "1", "nested" to mapOf("b" to "2", "deep" to mapOf("c" to "3")))

            repository.hasValue(name) shouldBe false

            repository.setValue(name, nested)

            repository.hasValue(name) shouldBe true
            repository.latestVersion(name)?.version shouldBe 0

            val loaded = repository.latestMap(name)!!
            loaded shouldBe nested
            // explicitly read each level
            loaded["a"] shouldBe "1"
            loaded.child("nested")["b"] shouldBe "2"
            loaded.child("nested").child("deep")["c"] shouldBe "3"
        }

        @Test
        fun `a nested map is stored and loaded by entity`() {
            val id = EntityId(UUID.randomUUID())
            val name = randomName()
            val nested = mapOf("a" to "1", "nested" to mapOf("b" to "2", "deep" to mapOf("c" to "3")))

            repository.setValue(name, id, nested)

            repository.latestMap(name, id) shouldBe nested
            repository.latestVersion(name, id)?.version shouldBe 0
            // not visible without the entity scope
            repository.hasValue(name) shouldBe false
        }

        @Test
        fun `a three level nested map re-versions and the latest reflects a deep update`() {
            val name = randomName()

            repository.setValue(name, mapOf("a" to "1", "nested" to mapOf("b" to "2", "deep" to mapOf("c" to "3"))))
            repository.latestVersion(name)?.version shouldBe 0

            // change the level-3 value and add a level-3 sibling
            val updated = mapOf("a" to "1", "nested" to mapOf("b" to "2", "deep" to mapOf("c" to "changed", "d" to "4")))
            repository.setValue(name, updated)

            repository.latestMap(name) shouldBe updated
            repository.latestVersion(name)?.version shouldBe 1

            val loaded = repository.latestMap(name)!!
            loaded.child("nested").child("deep")["c"] shouldBe "changed"
            loaded.child("nested").child("deep")["d"] shouldBe "4"
        }

        @Test
        fun `mixed scalar and nested entries coexist at the same level`() {
            val name = randomName()
            val mixed = mapOf("scalar" to "x", "sub" to mapOf("inner" to "y"))

            repository.setValue(name, mixed)

            repository.latestMap(name) shouldBe mixed
        }

        @Test
        fun `configurationValue without a name or entity throws`() {
            shouldThrow<RuntimeException> {
                repository.configurationValue(null, null)
            }
        }

        @Test
        fun `concurrent writers to the same entity scoped name allocate strictly sequential versions`() {
            val name = randomName()
            val id = EntityId(UUID.randomUUID())
            val threads = 4
            val writesPerThread = 5

            val executor = Executors.newFixedThreadPool(threads)
            try {
                val start = CountDownLatch(1)
                val futures =
                    (1..threads).map {
                        executor.submit {
                            start.await()
                            repeat(writesPerThread) { repository.setValue(name, id, randomName()) }
                        }
                    }
                start.countDown()
                futures.forEach { it.get(60, TimeUnit.SECONDS) }
            } finally {
                executor.shutdownNow()
            }

            repository.listVersions(name, id).map { it.version } shouldBe (0 until threads * writesPerThread).toList()
        }

        @Test
        fun `the schema rejects two root rows with the same entity name and version`() {
            val entity = UUID.randomUUID()
            val name = randomName()

            insertRow(entity, name, version = 0, parent = null)
            shouldThrow<DataAccessException> {
                insertRow(entity, name, version = 0, parent = null)
            }
        }

        @Test
        fun `the schema rejects two unnamed marker root rows with the same entity and version`() {
            val entity = UUID.randomUUID()

            insertRow(entity, name = null, version = 0, parent = null)
            shouldThrow<DataAccessException> {
                insertRow(entity, name = null, version = 0, parent = null)
            }
        }

        @Test
        fun `child rows may share entity name and version`() {
            val entity = UUID.randomUUID()
            val name = randomName()

            val root = insertRow(entity, name, version = 0, parent = null)
            insertRow(entity, name = null, version = 0, parent = root)
            insertRow(entity, name = null, version = 0, parent = root)
        }

        private fun insertRow(
            entity: UUID?,
            name: String?,
            version: Int,
            parent: UUID?,
        ): UUID {
            val id = UUID.randomUUID()
            dsl
                .insertInto(CONFIGURATION_VALUES)
                .columns(
                    CONFIGURATION_VALUES.ID,
                    CONFIGURATION_VALUES.ENTITY,
                    CONFIGURATION_VALUES.PARENT,
                    CONFIGURATION_VALUES.NAME,
                    CONFIGURATION_VALUES.VERSION,
                    CONFIGURATION_VALUES.TIMESTAMP,
                ).values(id, entity, parent, name, version, OffsetDateTime.now(ZoneOffset.UTC))
                .execute()
            return id
        }

        data class Object1(
            val string: String,
            val integer: Int,
            val boolean: Boolean,
            val nullable: String? = null,
        )
    }
