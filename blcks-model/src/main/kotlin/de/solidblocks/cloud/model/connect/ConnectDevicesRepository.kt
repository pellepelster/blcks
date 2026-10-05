package de.solidblocks.cloud.model.connect

import de.solidblocks.base.entities.ConnectDeviceId
import de.solidblocks.base.entities.ConnectDeviceName
import de.solidblocks.base.entities.TenantId
import de.solidblocks.cloud.model.BaseNamedRepository
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.ModelConstants.newResourceId
import de.solidblocks.cloud.model.Page
import de.solidblocks.cloud.model.db.tables.references.CONNECT_DEVICES
import de.solidblocks.cloud.model.db.tables.references.TENANTS
import de.solidblocks.cloud.model.resources.ResourcePermissions
import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.impl.DSL
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional

@Repository
class ConnectDevicesRepository(
    dsl: DSLContext,
) : BaseNamedRepository<ConnectDeviceEntity, ConnectDeviceId, ConnectDeviceName>(dsl) {
    private fun joins() =
        CONNECT_DEVICES
            .leftJoin(TENANTS)
            .on(CONNECT_DEVICES.TENANT.eq(TENANTS.ID))

    private fun where(
        permissions: ResourcePermissions,
        filter: Condition?,
    ) = DSL
        .noCondition()
        .and(filter)
        .and(createPermissionConditions(permissions.permissions, tenants = TENANTS))

    override fun list(
        permissions: ResourcePermissions,
        filter: Condition?,
        limit: Int?,
    ) = dsl
        .selectFrom(joins())
        .where(where(permissions, filter))
        .orderBy(ORDER)
        .apply { limit?.let { this.limit(it) } }
        .fetch()
        .map { it.toConnectDeviceEntity() }

    fun page(
        tenant: TenantId,
        permissions: ResourcePermissions,
        page: Int,
        pageSize: Int,
    ): Page<ConnectDeviceEntity> {
        val where = where(permissions, CONNECT_DEVICES.TENANT.eq(tenant.uuid))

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
                    .map { it.toConnectDeviceEntity() }
            },
        )
    }

    override fun get(
        id: ConnectDeviceId,
        permissions: ResourcePermissions,
    ) = list(permissions, CONNECT_DEVICES.ID.eq(id.uuid)).singleOrNull()

    override fun get(
        name: ConnectDeviceName,
        permissions: ResourcePermissions,
    ) = list(permissions, CONNECT_DEVICES.NAME.eq(name.name)).singleByName(name)

    fun list(
        tenant: TenantId,
        permissions: ResourcePermissions,
    ) = list(permissions, CONNECT_DEVICES.TENANT.eq(tenant.uuid))

    fun get(
        tenant: TenantId,
        name: ConnectDeviceName,
        permissions: ResourcePermissions,
    ) = list(permissions, CONNECT_DEVICES.TENANT.eq(tenant.uuid).and(CONNECT_DEVICES.NAME.eq(name.name))).singleOrNull()

    fun getByPublicKey(
        tenant: TenantId,
        publicKey: String,
        permissions: ResourcePermissions,
    ) = list(
        permissions,
        CONNECT_DEVICES.TENANT.eq(tenant.uuid).and(CONNECT_DEVICES.PUBLIC_KEY.eq(publicKey)),
    ).singleOrNull()

    @Transactional
    fun ensure(
        tenant: TenantId,
        proposedName: String,
        publicKey: String,
        permissions: ResourcePermissions,
    ): ConnectDeviceEntity {
        getByPublicKey(tenant, publicKey, permissions)?.let { return it }

        repeat(ALLOCATION_ATTEMPTS) {
            val existing = list(permissions, CONNECT_DEVICES.TENANT.eq(tenant.uuid))
            val address = ConnectNetwork.deviceAddress(ConnectNetwork.nextFreeIndex(existing.map { it.address }))
            val name = freeName(proposedName, existing.map { it.name.name }.toSet())
            val id = ConnectDeviceId(newId())

            val inserted =
                dsl
                    .insertInto(CONNECT_DEVICES)
                    .columns(
                        CONNECT_DEVICES.ID,
                        CONNECT_DEVICES.NAME,
                        CONNECT_DEVICES.RESOURCE_ID,
                        CONNECT_DEVICES.TENANT,
                        CONNECT_DEVICES.PUBLIC_KEY,
                        CONNECT_DEVICES.ADDRESS,
                        CONNECT_DEVICES.CREATED,
                    ).values(id.uuid, name.name, newResourceId(), tenant.uuid, publicKey, address, modelNow())
                    .onConflictDoNothing()
                    .execute()

            if (inserted > 0) {
                return checkNotNull(get(id, permissions)) {
                    "created connect device ${id.uuid} is not visible with the given permissions"
                }
            }

            getByPublicKey(tenant, publicKey, permissions)?.let { return it }
        }

        throw IllegalStateException("could not enrol a connect device after $ALLOCATION_ATTEMPTS attempts")
    }

    private fun freeName(
        proposed: String,
        taken: Set<String>,
    ): ConnectDeviceName {
        if (proposed !in taken) return ConnectDeviceName(proposed)

        for (suffix in 2..MAX_NAME_ATTEMPTS) {
            val candidate = "$proposed-$suffix"
            if (candidate !in taken) return ConnectDeviceName(candidate)
        }

        throw IllegalStateException("no free name for a connect device called '$proposed'")
    }

    @Transactional
    fun touch(id: ConnectDeviceId) {
        dsl
            .update(CONNECT_DEVICES)
            .set(CONNECT_DEVICES.LAST_SEEN, modelNow())
            .where(CONNECT_DEVICES.ID.eq(id.uuid))
            .execute()
    }

    @Transactional
    fun delete(
        id: ConnectDeviceId,
        permissions: ResourcePermissions,
    ): Boolean {
        get(id, permissions) ?: return false

        return dsl
            .deleteFrom(CONNECT_DEVICES)
            .where(CONNECT_DEVICES.ID.eq(id.uuid))
            .execute() > 0
    }

    companion object {
        private val ORDER = listOf(CONNECT_DEVICES.CREATED.asc(), CONNECT_DEVICES.ID.asc())

        private const val ALLOCATION_ATTEMPTS = 5

        private const val MAX_NAME_ATTEMPTS = 100
    }
}
