package de.solidblocks.cloud.model

import de.solidblocks.cloud.model.db.tables.references.ACTIVITY_LOG
import de.solidblocks.cloud.model.db.tables.references.CONFIGURATION_VALUES
import de.solidblocks.cloud.model.db.tables.references.DEPLOYMENTS
import de.solidblocks.cloud.model.db.tables.references.ENTITY_HEALTH
import de.solidblocks.cloud.model.db.tables.references.ENTITY_STATUS
import de.solidblocks.cloud.model.db.tables.references.ENVIRONMENTS
import de.solidblocks.cloud.model.db.tables.references.PROVIDERS
import de.solidblocks.cloud.model.db.tables.references.RESOURCE_GROUPS
import de.solidblocks.cloud.model.db.tables.references.SERVERS
import de.solidblocks.cloud.model.db.tables.references.SERVER_TYPES
import de.solidblocks.cloud.model.db.tables.references.SERVICES
import de.solidblocks.cloud.model.db.tables.references.SERVICE_LINKS
import de.solidblocks.cloud.model.db.tables.references.SERVICE_LINK_VARIABLES
import de.solidblocks.cloud.model.db.tables.references.SHEDLOCK
import de.solidblocks.cloud.model.db.tables.references.TENANTS
import de.solidblocks.cloud.model.db.tables.references.USERS
import org.jooq.DSLContext
import org.jooq.Table
import org.junit.jupiter.api.BeforeEach
import org.springframework.boot.test.context.SpringBootTest

/**
 * Base class for the model repository tests. Boots [ModelTestConfiguration] and,
 * before each test, deletes every table in foreign-key-safe order so each test
 * starts from a clean database regardless of what previous tests left behind.
 */
@SpringBootTest(classes = [ModelTestConfiguration::class])
abstract class ModelRepositoryTest(
    private val dsl: DSLContext,
) {
    @BeforeEach
    fun cleanAllTables() {
        TABLES_IN_DELETION_ORDER.forEach { dsl.deleteFrom(it).execute() }
    }

    companion object {
        // Children before parents so a delete is never blocked by a foreign key.
        private val TABLES_IN_DELETION_ORDER: List<Table<*>> =
            listOf(
                ACTIVITY_LOG,
                SERVICE_LINK_VARIABLES,
                SERVICE_LINKS,
                DEPLOYMENTS,
                SERVERS,
                SERVICES,
                SERVER_TYPES,
                ENVIRONMENTS,
                RESOURCE_GROUPS,
                USERS,
                ENTITY_STATUS,
                ENTITY_HEALTH,
                CONFIGURATION_VALUES,
                PROVIDERS,
                TENANTS,
                SHEDLOCK,
            )
    }
}
