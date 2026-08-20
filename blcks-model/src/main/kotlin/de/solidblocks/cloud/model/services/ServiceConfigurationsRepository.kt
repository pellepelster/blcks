package de.solidblocks.cloud.model.services

import de.solidblocks.base.entities.ServiceId
import de.solidblocks.cloud.model.configuration.VersionedConfigurationsRepository
import de.solidblocks.cloud.model.db.tables.records.ServiceConfigurationsRecord
import de.solidblocks.cloud.model.db.tables.references.SERVICE_CONFIGURATIONS
import org.jooq.DSLContext
import org.springframework.stereotype.Repository

/**
 * The configuration documents of a service, one per version. Versions are allocated by
 * [ServicesRepository] on the services row; deployments and artifact links reference
 * `(service, version)` here by composite foreign key, so neither can name a version that
 * does not exist.
 */
@Repository
class ServiceConfigurationsRepository(
    dsl: DSLContext,
) : VersionedConfigurationsRepository<ServiceConfigurationsRecord, ServiceId>(
        dsl,
        SERVICE_CONFIGURATIONS,
        SERVICE_CONFIGURATIONS.SERVICE,
        SERVICE_CONFIGURATIONS.VERSION,
        SERVICE_CONFIGURATIONS.DOCUMENT,
        SERVICE_CONFIGURATIONS.CREATED,
    )
