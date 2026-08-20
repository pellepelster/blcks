package de.solidblocks.cloud.model.artifacts

import de.solidblocks.base.entities.ArtifactId
import de.solidblocks.base.entities.ArtifactResourceId
import de.solidblocks.base.entities.EntityId
import de.solidblocks.base.entities.ResourceGroupId
import de.solidblocks.base.entities.ResourceGroupName
import de.solidblocks.base.entities.ResourceGroupResourceId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.ServiceName
import de.solidblocks.base.entities.ServiceResourceId
import de.solidblocks.cloud.model.BaseRepository
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.ModelConstants.newResourceId
import de.solidblocks.cloud.model.db.tables.references.ARTIFACTS
import de.solidblocks.cloud.model.db.tables.references.RESOURCE_GROUPS
import de.solidblocks.cloud.model.db.tables.references.SERVICES
import de.solidblocks.cloud.model.db.tables.references.SERVICE_ARTIFACTS
import de.solidblocks.cloud.model.db.tables.references.TENANTS
import de.solidblocks.cloud.model.resourcegroups.ResourceGroupEntityReference
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.services.ServiceEntityReference
import de.solidblocks.cloud.model.tenants.toTenantEntityReference
import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.impl.DSL
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional

/**
 * Artifact rows. Unlike [de.solidblocks.cloud.model.secrets.SecretsRepository], artifacts are
 * surfaced by user-driven queries - they are listed and downloaded through the API - so every
 * read carries [ResourcePermissions] like the other entity repositories.
 */
@Repository
class ArtifactsRepository(
    dsl: DSLContext,
) : BaseRepository<ArtifactEntity, ArtifactId>(dsl) {
    /**
     * Inserts the next generation of [type] for [scope]. The generation is read and written
     * in one transaction, with `idx_artifacts_scope_generation` as the backstop: two
     * concurrent uploads cannot end up sharing a generation, and with it a blob path - the
     * loser's insert fails instead.
     */
    @Transactional
    fun <ID : EntityId> create(
        type: ArtifactType<ID>,
        scope: ID,
        filename: String,
        contentType: String?,
        sizeBytes: Long,
        sha256: String,
        permissions: ResourcePermissions,
    ): ArtifactEntity {
        val id = ArtifactId(newId())

        dsl
            .insertInto(ARTIFACTS)
            .columns(
                ARTIFACTS.ID,
                ARTIFACTS.RESOURCE_ID,
                ARTIFACTS.NAME,
                type.tableField,
                ARTIFACTS.GENERATION,
                ARTIFACTS.FILENAME,
                ARTIFACTS.CONTENT_TYPE,
                ARTIFACTS.SIZE_BYTES,
                ARTIFACTS.SHA256,
                ARTIFACTS.CREATED,
            ).values(
                id.uuid,
                newResourceId(),
                type.artifactName,
                scope.uuid,
                nextGeneration(type, scope),
                filename,
                contentType,
                sizeBytes,
                sha256,
                modelNow(),
            ).execute()

        return checkNotNull(get(id, permissions)) {
            "created artifact ${id.uuid} is not visible with the given permissions"
        }
    }

    /**
     * The one query; every accessor below narrows it with a filter. An artifact belongs to
     * its scope entity's tenant, which is reached through the service's resource group -
     * the same path [de.solidblocks.cloud.model.services.ServicesRepository] reads a service
     * under.
     */
    override fun list(
        permissions: ResourcePermissions,
        filter: Condition?,
        limit: Int?,
    ): List<ArtifactEntity> {
        val joins =
            ARTIFACTS
                .join(SERVICES)
                .on(ARTIFACTS.SERVICE.eq(SERVICES.ID))
                .join(RESOURCE_GROUPS)
                .on(SERVICES.RESOURCE_GROUP.eq(RESOURCE_GROUPS.ID))
                .join(TENANTS)
                .on(RESOURCE_GROUPS.TENANT.eq(TENANTS.ID))

        return dsl
            .selectFrom(joins)
            .where(
                DSL
                    .noCondition()
                    .and(filter)
                    .and(
                        createPermissionConditions(
                            permissions.permissions,
                            tenants = TENANTS,
                            resourceGroups = RESOURCE_GROUPS,
                        ),
                    ),
            ).orderBy(ARTIFACTS.GENERATION.desc())
            .apply { limit?.let { this.limit(it) } }
            .fetch()
            .map { it.toArtifactEntity() }
    }

    override fun get(
        id: ArtifactId,
        permissions: ResourcePermissions,
    ) = list(permissions, ARTIFACTS.ID.eq(id.uuid)).singleOrNull()

    /** Every generation of [type] for [scope], newest first. */
    fun <ID : EntityId> list(
        type: ArtifactType<ID>,
        scope: ID,
        permissions: ResourcePermissions,
    ) = list(permissions, scopeCondition(type, scope))

    /** The newest generation, or null when nothing was ever uploaded. */
    fun <ID : EntityId> latest(
        type: ArtifactType<ID>,
        scope: ID,
        permissions: ResourcePermissions,
    ) = list(type, scope, permissions).firstOrNull()

    fun <ID : EntityId> get(
        type: ArtifactType<ID>,
        scope: ID,
        generation: Int,
        permissions: ResourcePermissions,
    ) = list(permissions, scopeCondition(type, scope).and(ARTIFACTS.GENERATION.eq(generation))).singleOrNull()

    /**
     * Whether a configuration version of its service still references [id]; deleting one that is
     * referenced is refused. Answered from the link table rather than from the configuration
     * documents themselves: which json key holds an artifact is a service type's business, and
     * this layer has no way to know it.
     */
    fun isReferenced(id: ArtifactId) = dsl.fetchExists(SERVICE_ARTIFACTS, SERVICE_ARTIFACTS.ARTIFACT.eq(id.uuid))

    /**
     * Every artifact of [service] some configuration version references, in one query - so listing
     * a service's artifacts does not ask per row.
     */
    fun referencedArtifacts(service: ServiceId): Set<ArtifactId> =
        dsl
            .select(SERVICE_ARTIFACTS.ARTIFACT)
            .from(SERVICE_ARTIFACTS)
            .where(SERVICE_ARTIFACTS.SERVICE.eq(service.uuid))
            .fetch()
            .mapNotNull { it.value1()?.let(::ArtifactId) }
            .toSet()

    /**
     * Deletes the row outright - there is no soft delete, because the blob goes with it and
     * a row pointing at bytes that are gone is worse than no row. Refuses while a configuration
     * version references it; `fk_service_artifacts_artifact` would reject it anyway, this just
     * says why.
     */
    @Transactional
    fun delete(id: ArtifactId): Boolean {
        check(!isReferenced(id)) {
            "artifact ${id.uuid} is referenced by a configuration version and cannot be deleted"
        }
        return dsl.deleteFrom(ARTIFACTS).where(ARTIFACTS.ID.eq(id.uuid)).execute() == 1
    }

    private fun <ID : EntityId> scopeCondition(
        type: ArtifactType<ID>,
        scope: ID,
    ) = ARTIFACTS.NAME.eq(type.artifactName).and(type.tableField.eq(scope.uuid))

    private fun <ID : EntityId> nextGeneration(
        type: ArtifactType<ID>,
        scope: ID,
    ) = dsl
        .select(DSL.coalesce(DSL.max(ARTIFACTS.GENERATION), 0))
        .from(ARTIFACTS)
        .where(scopeCondition(type, scope))
        .fetchSingle()
        .value1()!! + 1
}

fun org.jooq.Record.toArtifactEntity(): ArtifactEntity {
    val type = ArtifactType.fromRecord(this)

    return ArtifactEntity(
        id = ArtifactId(get(ARTIFACTS.ID)!!),
        resourceId = ArtifactResourceId(get(ARTIFACTS.RESOURCE_ID)!!),
        type = type,
        scope = type.scopeIdOf(this),
        service =
            ServiceEntityReference(
                ServiceId(get(SERVICES.ID)!!),
                ServiceResourceId(get(SERVICES.RESOURCE_ID)!!),
                ServiceName(get(SERVICES.NAME)!!),
                get(SERVICES.TYPE)!!,
                ResourceGroupEntityReference(
                    ResourceGroupId(get(RESOURCE_GROUPS.ID)!!),
                    ResourceGroupResourceId(get(RESOURCE_GROUPS.RESOURCE_ID)!!),
                    ResourceGroupName(get(RESOURCE_GROUPS.NAME)!!),
                    toTenantEntityReference(),
                ),
            ),
        generation = get(ARTIFACTS.GENERATION)!!,
        filename = get(ARTIFACTS.FILENAME)!!,
        contentType = get(ARTIFACTS.CONTENT_TYPE),
        sizeBytes = get(ARTIFACTS.SIZE_BYTES)!!,
        sha256 = get(ARTIFACTS.SHA256)!!,
        created = get(ARTIFACTS.CREATED)!!.toInstant(),
    )
}

private fun ArtifactType<*>.scopeIdOf(record: org.jooq.Record) = scopeId(record.get(tableField)!!)
