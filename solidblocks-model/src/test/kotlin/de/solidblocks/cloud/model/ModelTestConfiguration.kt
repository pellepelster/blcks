package de.solidblocks.cloud.model

import org.springframework.boot.SpringBootConfiguration
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.context.annotation.Import

/**
 * Boots a minimal Spring context for the persistence layer against the local
 * Postgres `test` database (see `src/test/resources/application.yml`). Liquibase
 * auto-config applies the default changelog
 * (classpath:/db/changelog/db.changelog-master.yaml) and jOOQ auto-config
 * provides the DSLContext (lower-case rendering via [ModelConfiguration]).
 */
@SpringBootConfiguration
@EnableAutoConfiguration
@Import(ModelConfiguration::class)
class ModelTestConfiguration
