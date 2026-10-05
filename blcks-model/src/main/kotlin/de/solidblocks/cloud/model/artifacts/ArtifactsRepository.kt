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
import de.solidblocks.cloud.model.Page
import de.solidblocks.cloud.model.db.tables.references.ARTIFACTS
import de.solidblocks.cloud.model.db.tables.references.RESOURCE_GROUPS
import de.solidblocks.cloud.model.db.tables.references.SERVICES
import de.solidblocks.cloud.model.db.tables.references.SERVICE_ARTIFACTS
import de.solidblocks.cloud.model.db.tables.references.TENANTS
import de.solidblocks.cloud.model.references.ResourceGroupEntityReference
import de.solidblocks.cloud.model.references.ServiceEntityReference
import de.solidblocks.cloud.model.resources.ResourcePermissions
import de.solidblocks.cloud.model.tenants.toTenantEntityReference
import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.impl.DSL
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional

@Repository
class ArtifactsRepository(
    dsl: DSLContext,
) : BaseRepository<ArtifactEntity, ArtifactId>(dsl) {
    @Transactional
    fun <ID : EntityId> create(
        type: ArtifactType<ID>,
        scope: ID,
        filename: String,
        contentType: String?,
        sizeBytes: Long,
        sha256: String,
        permissions: ResourcePermissions,
        inspection: ArtifactInspection? = null,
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
                ARTIFACTS.FORMAT,
                ARTIFACTS.ENTRY_POINT,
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
                inspection?.format?.columnValue,
                inspection?.entryPoint,
                modelNow(),
            ).execute()

        return checkNotNull(get(id, permissions)) {
            "created artifact ${id.uuid} is not visible with the given permissions"
        }
    }

    override fun list(
        permissions: ResourcePermissions,
        filter: Condition?,
        limit: Int?,
    ): List<ArtifactEntity> =
        dsl
            .selectFrom(joins())
            .where(where(permissions, filter))
            .orderBy(ORDER)
            .apply { limit?.let { this.limit(it) } }
            .fetch()
            .map { it.toArtifactEntity() }

    private fun joins() =
        ARTIFACTS
            .join(SERVICES)
            .on(ARTIFACTS.SERVICE.eq(SERVICES.ID))
            .join(RESOURCE_GROUPS)
            .on(SERVICES.RESOURCE_GROUP.eq(RESOURCE_GROUPS.ID))
            .join(TENANTS)
            .on(RESOURCE_GROUPS.TENANT.eq(TENANTS.ID))

    private fun where(
        permissions: ResourcePermissions,
        filter: Condition?,
    ) = DSL
        .noCondition()
        .and(filter)
        .and(
            createPermissionConditions(
                permissions.permissions,
                tenants = TENANTS,
                resourceGroups = RESOURCE_GROUPS,
            ),
        )

    fun <ID : EntityId> page(
        type: ArtifactType<ID>,
        scope: ID,
        permissions: ResourcePermissions,
        page: Int,
        pageSize: Int,
    ): Page<ArtifactEntity> {
        val where = where(permissions, scopeCondition(type, scope))

        return pageOf(
            page,
            pageSize,
            count = { dsl.fetchCount(joins(), where) },
            window = { limit, offset ->
                dsl
                    .selectFrom(joins())
                    .where(where)
                    .orderBy(ORDER)
                    .limit(limit)
                    .offset(offset)
                    .fetch()
                    .map { it.toArtifactEntity() }
            },
        )
    }

    override fun get(
        id: ArtifactId,
        permissions: ResourcePermissions,
    ) = list(permissions, ARTIFACTS.ID.eq(id.uuid)).singleOrNull()

    fun <ID : EntityId> list(
        type: ArtifactType<ID>,
        scope: ID,
        permissions: ResourcePermissions,
    ) = list(permissions, scopeCondition(type, scope))

    fun <ID : EntityId> latest(
        type: ArtifactType<ID>,
        scope: ID,
        permissions: ResourcePermissions,
    ) = list(type, scope, permissions).firstOrNull()

    fun isReferenced(id: ArtifactId) = dsl.fetchExists(SERVICE_ARTIFACTS, SERVICE_ARTIFACTS.ARTIFACT.eq(id.uuid))

    fun referencedArtifacts(service: ServiceId): Set<ArtifactId> =
        dsl
            .select(SERVICE_ARTIFACTS.ARTIFACT)
            .from(SERVICE_ARTIFACTS)
            .where(SERVICE_ARTIFACTS.SERVICE.eq(service.uuid))
            .fetch()
            .mapNotNull { it.value1()?.let(::ArtifactId) }
            .toSet()

    @Transactional
    fun delete(id: ArtifactId): Boolean {
        check(!isReferenced(id)) {
            "artifact ${id.uuid} is referenced by a configuration version and cannot be deleted"
        }
        return dsl.deleteFrom(ARTIFACTS).where(ARTIFACTS.ID.eq(id.uuid)).execute() == 1
    }

    @Transactional
    fun recordInspection(
        id: ArtifactId,
        inspection: ArtifactInspection,
    ): Boolean =
        dsl
            .update(ARTIFACTS)
            .set(ARTIFACTS.FORMAT, inspection.format.columnValue)
            .set(ARTIFACTS.ENTRY_POINT, inspection.entryPoint)
            .where(ARTIFACTS.ID.eq(id.uuid))
            .and(ARTIFACTS.FORMAT.isNull)
            .execute() == 1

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

    companion object {
        private val ORDER = listOf(ARTIFACTS.GENERATION.desc())
    }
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
                get(SERVICES.VERSION)!!,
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
        inspection = toArtifactInspection(),
        created = get(ARTIFACTS.CREATED)!!.toInstant(),
    )
}

private fun ArtifactType<*>.scopeIdOf(record: org.jooq.Record) = scopeId(record.get(tableField)!!)

private fun org.jooq.Record.toArtifactInspection(): ArtifactInspection? {
    val format = get(ARTIFACTS.FORMAT) ?: return null
    val entryPoint = checkNotNull(get(ARTIFACTS.ENTRY_POINT)) { "artifact ${get(ARTIFACTS.ID)} has a format but no entry point" }
    return ArtifactInspection(ArtifactFormat.fromColumn(format), entryPoint)
}
