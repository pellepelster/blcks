package de.solidblocks.backend.persistence

import de.solidblocks.model.UserRepository
import org.jooq.DSLContext
import org.jooq.conf.RenderNameCase
import org.jooq.conf.Settings
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * Wires the jOOQ-based persistence layer from `solidblocks-model`.
 *
 * The jOOQ sources are generated against H2 (which upper-cases unquoted
 * identifiers) but run against Postgres (which lower-cases them). Rendering names
 * in lower case keeps the generated `USERS`/`NAME` references matching the actual
 * objects — the same workaround used in `UserRepositoryTest`.
 */
@Configuration
class PersistenceConfig {
    /** Picked up automatically by Spring Boot's jOOQ autoconfiguration. */
    @Bean
    fun jooqSettings(): Settings = Settings().withRenderNameCase(RenderNameCase.LOWER)

    @Bean
    fun userRepository(dsl: DSLContext): UserRepository = UserRepository(dsl)
}
