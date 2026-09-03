package de.solidblocks.cloud.model.log

import de.solidblocks.base.entities.ActivityLogId
import de.solidblocks.base.entities.DeploymentId
import de.solidblocks.base.entities.DeploymentResourceId
import de.solidblocks.base.entities.DomainId
import de.solidblocks.base.entities.DomainName
import de.solidblocks.base.entities.DomainResourceId
import de.solidblocks.base.entities.Entity
import de.solidblocks.base.entities.EntityId
import de.solidblocks.base.entities.EnvironmentId
import de.solidblocks.base.entities.LogsAccountId
import de.solidblocks.base.entities.ResourceGroupId
import de.solidblocks.base.entities.ResourceGroupName
import de.solidblocks.base.entities.ResourceGroupResourceId
import de.solidblocks.base.entities.ServerId
import de.solidblocks.base.entities.ServerName
import de.solidblocks.base.entities.ServerResourceId
import de.solidblocks.base.entities.ServiceId
import de.solidblocks.base.entities.ServiceName
import de.solidblocks.base.entities.ServiceResourceId
import de.solidblocks.base.entities.TenantId
import de.solidblocks.base.entities.TenantName
import de.solidblocks.base.entities.TenantResourceId
import de.solidblocks.base.entities.UserId
import de.solidblocks.cloud.model.BaseRepository.Companion.createPermissionConditions
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.db.tables.ActivityLog
import de.solidblocks.cloud.model.db.tables.references.ACTIVITY_LOG
import de.solidblocks.cloud.model.db.tables.references.DEPLOYMENTS
import de.solidblocks.cloud.model.db.tables.references.DOMAINS
import de.solidblocks.cloud.model.db.tables.references.ENVIRONMENTS
import de.solidblocks.cloud.model.db.tables.references.RESOURCE_GROUPS
import de.solidblocks.cloud.model.db.tables.references.SERVERS
import de.solidblocks.cloud.model.db.tables.references.SERVICES
import de.solidblocks.cloud.model.db.tables.references.TENANTS
import de.solidblocks.cloud.model.environments.toEnvironmentEntityReference
import de.solidblocks.cloud.model.references.DeploymentEntityReference
import de.solidblocks.cloud.model.references.DomainEntityReference
import de.solidblocks.cloud.model.references.ResourceGroupEntityReference
import de.solidblocks.cloud.model.references.ServerEntityReference
import de.solidblocks.cloud.model.references.ServiceEntityReference
import de.solidblocks.cloud.model.references.TenantEntityReference
import de.solidblocks.cloud.model.resources.ResourcePermissions
import org.jooq.DSLContext
import org.jooq.Record
import org.jooq.Table
import org.jooq.impl.DSL
import org.springframework.stereotype.Repository
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset

@Repository
class ActivityLogsRepository(
    val dsl: DSLContext,
) {
    /**
     * Appends a log entry and returns its id. Deliberately does not return the [ActivityLogEntity]:
     * hydrating it would require a read-back, and the caller's permissions may not cover the entry
     * it just wrote - readers go through [get]/[list] with their own permissions instead.
     *
     * Passing [parent] hangs the entry under an existing one, so a multi-step operation reads as a
     * tree instead of a run of unrelated lines.
     */
    fun log(
        entity: Entity<*>,
        severity: ActivityLogSeverity,
        line: String,
        actor: UserId?,
        parent: ActivityLogId? = null,
    ): ActivityLogId {
        val id = ActivityLogId(newId())
        val expanded = entity.expand()

        // A root is its own root, a child inherits its parent's, so a whole tree is one
        // `root in (...)` fetch however deep it nests. Reading it back off the parent row inside
        // the insert keeps `root` out of the API and costs no extra round trip.
        val parentEntry = ACTIVITY_LOG.`as`("parent_entry")
        val root =
            parent?.let {
                DSL.field(DSL.select(parentEntry.ROOT).from(parentEntry).where(parentEntry.ID.eq(it.uuid)))
            } ?: DSL.value(id.uuid)

        dsl
            .insertInto(ACTIVITY_LOG)
            .columns(
                ACTIVITY_LOG.ID,
                ACTIVITY_LOG.TENANT,
                ACTIVITY_LOG.RESOURCE_GROUP,
                ACTIVITY_LOG.ENVIRONMENT,
                ACTIVITY_LOG.SERVICE,
                ACTIVITY_LOG.DEPLOYMENT,
                ACTIVITY_LOG.SERVER,
                ACTIVITY_LOG.DOMAIN,
                ACTIVITY_LOG.ACTOR,
                ACTIVITY_LOG.LINE,
                ACTIVITY_LOG.TIMESTAMP,
                ACTIVITY_LOG.SEVERITY,
                ACTIVITY_LOG.PARENT,
                ACTIVITY_LOG.ROOT,
            ).values(
                DSL.value(id.uuid),
                DSL.value(expanded.tenant?.uuid),
                DSL.value(expanded.resourceGroup?.uuid),
                DSL.value(expanded.environment?.uuid),
                DSL.value(expanded.service?.uuid),
                DSL.value(expanded.deployment?.uuid),
                DSL.value(expanded.server?.uuid),
                DSL.value(expanded.domain?.uuid),
                DSL.value(actor?.uuid),
                DSL.value(line),
                DSL.value(modelNow()),
                DSL.value(severity.name),
                DSL.value(parent?.uuid),
                root,
            ).execute()

        return id
    }

    /**
     * Looks an entry up by its own id, sub-entry or not - unlike [list], which pages over root
     * entries.
     */
    fun get(
        id: ActivityLogId,
        permissions: ResourcePermissions,
    ) = dsl
        .selectFrom(joins())
        .where(ACTIVITY_LOG.ID.eq(id.uuid).and(permissionConditions(permissions)))
        .fetchOne()
        ?.toActivityLogEntity()

    /**
     * A page of root entries, each immediately followed by its sub-entries. [total] counts roots,
     * so a page holds [pageSize] trees rather than [pageSize] lines.
     *
     * [id] and [since] match anywhere in a tree, not only on its root. An operation logs its start
     * against the entity it was requested on and its steps against whatever they touch, so matching
     * roots alone would drop an entry from the log of the entity it was recorded against as soon as
     * someone wrapped it in a scope. Visibility stays a property of the root: a caller who may read
     * the root reads its whole tree.
     *
     * [environment] narrows the match to entries recorded in one environment, which is how a
     * reader of a service that runs in several asks for the log of one of them. It narrows and does
     * not replace [id]: an entry has to match both, so a service's own lines - a create, an update,
     * anything the service has without an environment - are not in that log, because they did not
     * happen in an environment.
     */
    fun list(
        permissions: ResourcePermissions,
        id: EntityId,
        page: Int,
        pageSize: Int,
        since: Instant? = null,
        environment: EnvironmentId? = null,
    ): ActivityLogPage {
        val matched = ACTIVITY_LOG.`as`("matched")
        val matchingRoots =
            DSL
                .select(matched.ROOT)
                .from(matched)
                .where(
                    entitiesFilter(matched, id)
                        .and(sinceFilter(matched, since))
                        .and(environmentFilter(matched, environment)),
                )

        val permissionConditions = permissionConditions(permissions)

        val where =
            ACTIVITY_LOG.PARENT.isNull
                .and(ACTIVITY_LOG.ROOT.`in`(matchingRoots))
                .and(permissionConditions)

        val total = dsl.fetchCount(joins(), where).toLong()

        val roots =
            dsl
                .selectFrom(joins())
                .where(where)
                // Id is a time-ordered UUIDv7, so it breaks timestamp ties by insertion order.
                .orderBy(ACTIVITY_LOG.TIMESTAMP.desc(), ACTIVITY_LOG.ID.desc())
                .limit(pageSize)
                .offset(page * pageSize)
                .fetch()
                .map { it.toActivityLogEntity() }

        if (roots.isEmpty()) {
            return ActivityLogPage(roots, total, page, pageSize)
        }

        val subEntries =
            dsl
                .selectFrom(joins())
                .where(
                    ACTIVITY_LOG.ROOT
                        .`in`(roots.map { it.id.uuid })
                        .and(ACTIVITY_LOG.PARENT.isNotNull)
                        .and(permissionConditions),
                )
                // Oldest first: sub-entries read as the sequence of steps they record.
                .orderBy(ACTIVITY_LOG.TIMESTAMP.asc(), ACTIVITY_LOG.ID.asc())
                .fetch()
                .map { it.toActivityLogEntity() }

        return ActivityLogPage(flatten(roots, subEntries), total, page, pageSize)
    }

    private fun entitiesFilter(
        log: ActivityLog,
        id: EntityId,
    ) = log.ID
        .eq(id.uuid)
        .or(log.TENANT.eq(id.uuid))
        .or(log.RESOURCE_GROUP.eq(id.uuid))
        .or(log.ENVIRONMENT.eq(id.uuid))
        .or(log.SERVICE.eq(id.uuid))
        .or(log.DEPLOYMENT.eq(id.uuid))
        .or(log.SERVER.eq(id.uuid))
        .or(log.DOMAIN.eq(id.uuid))

    private fun environmentFilter(
        log: ActivityLog,
        environment: EnvironmentId?,
    ) = environment?.let { log.ENVIRONMENT.eq(it.uuid) } ?: DSL.noCondition()

    private fun sinceFilter(
        log: ActivityLog,
        since: Instant?,
    ) = since?.let { log.TIMESTAMP.greaterOrEqual(OffsetDateTime.ofInstant(it, ZoneOffset.UTC)) }
        ?: DSL.noCondition()

    /**
     * Each root followed by its own sub-tree, so a reader can indent by walking the list once. The
     * walk starts at the roots, so an entry the permissions filtered out takes its sub-tree with it
     * rather than leaving the children behind without a parent to nest under.
     */
    private fun flatten(
        roots: List<ActivityLogEntity>,
        subEntries: List<ActivityLogEntity>,
    ): List<ActivityLogEntity> {
        val byParent = subEntries.groupBy { it.parent }
        val flattened = mutableListOf<ActivityLogEntity>()

        fun append(entry: ActivityLogEntity) {
            flattened.add(entry)
            byParent[entry.id]?.forEach(::append)
        }

        roots.forEach(::append)
        return flattened
    }

    private fun permissionConditions(permissions: ResourcePermissions) =
        createPermissionConditions(
            permissions.permissions,
            tenants = TENANTS,
            resourceGroups = RESOURCE_GROUPS,
            environments = ENVIRONMENTS,
        )

    private fun joins(): Table<out Record> =
        ACTIVITY_LOG
            .leftJoin(TENANTS)
            .on(ACTIVITY_LOG.TENANT.eq(TENANTS.ID))
            .leftJoin(RESOURCE_GROUPS)
            .on(ACTIVITY_LOG.RESOURCE_GROUP.eq(RESOURCE_GROUPS.ID))
            .leftJoin(ENVIRONMENTS)
            .on(ACTIVITY_LOG.ENVIRONMENT.eq(ENVIRONMENTS.ID))
            .leftJoin(SERVICES)
            .on(ACTIVITY_LOG.SERVICE.eq(SERVICES.ID))
            .leftJoin(DEPLOYMENTS)
            .on(ACTIVITY_LOG.DEPLOYMENT.eq(DEPLOYMENTS.ID))
            .leftJoin(SERVERS)
            .on(ACTIVITY_LOG.SERVER.eq(SERVERS.ID))
            .leftJoin(DOMAINS)
            .on(ACTIVITY_LOG.DOMAIN.eq(DOMAINS.ID))

    private fun Record.tenantReference() =
        get(TENANTS.ID)?.let {
            TenantEntityReference(
                TenantId(it),
                TenantResourceId(get(TENANTS.RESOURCE_ID)!!),
                TenantName(get(TENANTS.NAME)!!),
                LogsAccountId(get(TENANTS.LOGS_ACCOUNT_ID)!!),
            )
        }

    private fun Record.resourceGroupReference() =
        get(RESOURCE_GROUPS.ID)?.let {
            ResourceGroupEntityReference(
                ResourceGroupId(it),
                ResourceGroupResourceId(get(RESOURCE_GROUPS.RESOURCE_ID)!!),
                ResourceGroupName(get(RESOURCE_GROUPS.NAME)!!),
                tenantReference()!!,
            )
        }

    private fun Record.toActivityLogEntity() =
        ActivityLogEntity(
            id = ActivityLogId(get(ACTIVITY_LOG.ID)!!),
            line = get(ACTIVITY_LOG.LINE)!!,
            severity = ActivityLogSeverity.valueOf(get(ACTIVITY_LOG.SEVERITY)!!),
            timestamp = get(ACTIVITY_LOG.TIMESTAMP)!!.toInstant(),
            parent = get(ACTIVITY_LOG.PARENT)?.let { ActivityLogId(it) },
            tenant = tenantReference(),
            // `expand` fills a row's parent columns together with the entity's own, so whenever
            // a resource group is set its tenant is, and whenever a service is set both are.
            resourceGroup = resourceGroupReference(),
            environment = get(ENVIRONMENTS.ID)?.let { toEnvironmentEntityReference(tenantReference()!!) },
            service =
                get(SERVICES.ID)?.let {
                    ServiceEntityReference(
                        ServiceId(it),
                        ServiceResourceId(get(SERVICES.RESOURCE_ID)!!),
                        ServiceName(get(SERVICES.NAME)!!),
                        get(SERVICES.TYPE)!!,
                        get(SERVICES.VERSION)!!,
                        resourceGroupReference()!!,
                    )
                },
            deployment =
                get(DEPLOYMENTS.ID)?.let {
                    DeploymentEntityReference(
                        DeploymentId(it),
                        DeploymentResourceId(get(DEPLOYMENTS.RESOURCE_ID)!!),
                    )
                },
            server =
                get(SERVERS.ID)?.let {
                    ServerEntityReference(
                        ServerId(it),
                        ServerResourceId(get(SERVERS.RESOURCE_ID)!!),
                        ServerName(get(SERVERS.NAME)!!),
                    )
                },
            domain =
                get(DOMAINS.ID)?.let {
                    DomainEntityReference(
                        DomainId(it),
                        DomainResourceId(get(DOMAINS.RESOURCE_ID)!!),
                        DomainName(get(DOMAINS.NAME)!!),
                    )
                },
            actor = get(ACTIVITY_LOG.ACTOR)?.let { UserId(it) },
        )
}
