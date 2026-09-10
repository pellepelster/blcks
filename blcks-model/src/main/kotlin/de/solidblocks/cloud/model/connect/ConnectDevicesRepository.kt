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

/**
 * The devices a tenant reaches its services from. Rows are listed in a stable order: the peer list
 * becomes a role variable, and one that reads differently on every query would change the
 * fingerprint of the wireguard role on every diff.
 */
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

    /** One page of the devices of [tenant], in the order [ORDER] fixes. */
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

    // a name is unique within a tenant (idx_connect_devices_tenant_name), so singleOrNull never sees ambiguity
    fun get(
        tenant: TenantId,
        name: ConnectDeviceName,
        permissions: ResourcePermissions,
    ) = list(permissions, CONNECT_DEVICES.TENANT.eq(tenant.uuid).and(CONNECT_DEVICES.NAME.eq(name.name))).singleOrNull()

    /**
     * The device this public key belongs to, which is what makes enrolling the same machine twice
     * free; one key is one device (idx_connect_devices_tenant_public_key).
     */
    fun getByPublicKey(
        tenant: TenantId,
        publicKey: String,
        permissions: ResourcePermissions,
    ) = list(
        permissions,
        CONNECT_DEVICES.TENANT.eq(tenant.uuid).and(CONNECT_DEVICES.PUBLIC_KEY.eq(publicKey)),
    ).singleOrNull()

    /**
     * The device holding [publicKey], enrolling it if this tenant has never seen it.
     *
     * Every collision is resolved rather than reported. Two machines proposing one name both get a
     * device, the second under a numbered name. Two enrolments racing for one address leave one
     * insert doing nothing, and the loser picks the next free address. A public key that is already
     * enrolled returns its existing row.
     *
     * The insert does nothing on conflict rather than raising one, because a constraint violation
     * would abort the transaction and leave nothing to retry in.
     */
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

            // Something was taken between reading and writing. If it was this key, the device
            // exists now and is the answer; otherwise pick again.
            getByPublicKey(tenant, publicKey, permissions)?.let { return it }
        }

        throw IllegalStateException("could not enrol a connect device after $ALLOCATION_ATTEMPTS attempts")
    }

    /**
     * [proposed] if nothing holds it, else the lowest free numbered variant. Names are unique within
     * a tenant so a device can be named in a command, and two machines share a hostname often.
     */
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

    /** Records that the device was used, which is what says a device has fallen out of use. */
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
        // through get, so a device outside these permissions is not deleted by naming its id
        get(id, permissions) ?: return false

        return dsl
            .deleteFrom(CONNECT_DEVICES)
            .where(CONNECT_DEVICES.ID.eq(id.uuid))
            .execute() > 0
    }

    companion object {
        /**
         * A total order over the devices. `created` alone can tie at microsecond precision, so the
         * id settles it; without a total order two reads of one page can answer different rows.
         */
        private val ORDER = listOf(CONNECT_DEVICES.CREATED.asc(), CONNECT_DEVICES.ID.asc())

        private const val ALLOCATION_ATTEMPTS = 5

        private const val MAX_NAME_ATTEMPTS = 100
    }
}
