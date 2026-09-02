package de.solidblocks.cloud.model.connect

import de.solidblocks.base.entities.ConnectDeviceId
import de.solidblocks.base.entities.ConnectDeviceName
import de.solidblocks.base.entities.TenantId
import de.solidblocks.cloud.model.BaseNamedRepository
import de.solidblocks.cloud.model.ModelConstants.modelNow
import de.solidblocks.cloud.model.ModelConstants.newId
import de.solidblocks.cloud.model.ModelConstants.newResourceId
import de.solidblocks.cloud.model.db.tables.references.CONNECT_DEVICES
import de.solidblocks.cloud.model.db.tables.references.TENANTS
import de.solidblocks.cloud.model.resources.ResourcePermissions
import org.jooq.Condition
import org.jooq.DSLContext
import org.jooq.impl.DSL
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional

/**
 * The devices a tenant reaches its services from.
 *
 * Rows are listed in a stable order, which matters more here than it looks: the peer list becomes
 * a role variable, and a role variable that reads differently on every query would change the
 * fingerprint of the wireguard role on every diff and apply the roles again forever.
 */
@Repository
class ConnectDevicesRepository(
    dsl: DSLContext,
) : BaseNamedRepository<ConnectDeviceEntity, ConnectDeviceId, ConnectDeviceName>(dsl) {
    override fun list(
        permissions: ResourcePermissions,
        filter: Condition?,
        limit: Int?,
    ) = dsl
        .selectFrom(
            CONNECT_DEVICES
                .leftJoin(TENANTS)
                .on(CONNECT_DEVICES.TENANT.eq(TENANTS.ID)),
        ).where(
            DSL
                .noCondition()
                .and(filter)
                .and(createPermissionConditions(permissions.permissions, tenants = TENANTS)),
        )
        // created alone can tie at microsecond precision, so the id settles it and the
        // order is total
        .orderBy(CONNECT_DEVICES.CREATED.asc(), CONNECT_DEVICES.ID.asc())
        .apply { limit?.let { this.limit(it) } }
        .fetch()
        .map { it.toConnectDeviceEntity() }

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
     * Everything that can collide here is resolved rather than reported. Two machines proposing one
     * name both get a device, the second under a numbered name - an implicit enrolment must not
     * fail because two laptops have the same hostname. Two enrolments racing for one address make
     * one of the inserts do nothing, and the loser picks the next free address instead. And a
     * public key that is already enrolled returns its existing row, before and after the insert,
     * so a race on that ends with one device rather than a failure.
     *
     * The insert does nothing on conflict rather than raising one: a constraint violation would
     * abort the transaction, and there would be nothing left to retry in.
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
     * [proposed] if nothing holds it, else the lowest numbered variant that is free. Names are
     * unique within a tenant so that a device can be named in a command, and two machines called
     * the same thing is ordinary rather than exceptional.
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
        private const val ALLOCATION_ATTEMPTS = 5

        private const val MAX_NAME_ATTEMPTS = 100
    }
}
