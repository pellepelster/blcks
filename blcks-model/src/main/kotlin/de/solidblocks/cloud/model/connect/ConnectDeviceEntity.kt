package de.solidblocks.cloud.model.connect

import de.solidblocks.base.entities.ConnectDeviceId
import de.solidblocks.base.entities.ConnectDeviceName
import de.solidblocks.base.entities.ConnectDeviceResourceId
import de.solidblocks.base.entities.NamedResourceEntity
import de.solidblocks.cloud.model.db.tables.references.CONNECT_DEVICES
import de.solidblocks.cloud.model.references.TenantEntityReference
import de.solidblocks.cloud.model.tenants.toTenantEntityReference
import java.time.Instant

/**
 * One machine a tenant reaches its services from, as a wireguard peer.
 *
 * The device generates its own key pair and sends only [publicKey], so nothing stored here can
 * open a tunnel: what identifies the device to a server is the half it kept. That is also why a
 * device is never handed a key by the controller - two machines sharing one would fight over the
 * endpoint the server records for that peer, and neither tunnel would work.
 *
 * A device belongs to a tenant and to nothing smaller, because it is installed as a peer on every
 * server that tenant has.
 */
data class ConnectDeviceEntity(
    override val id: ConnectDeviceId,
    override val resourceId: ConnectDeviceResourceId,
    override val name: ConnectDeviceName,
    val tenant: TenantEntityReference,
    /** base64 curve25519, the spelling wireguard itself uses. */
    val publicKey: String,
    /** This device's address inside the tunnel, allocated once and kept. */
    val address: String,
    val created: Instant,
    /** When the device last asked to connect, or null if it never has since it was enrolled. */
    val lastSeen: Instant?,
) : NamedResourceEntity<ConnectDeviceId, ConnectDeviceResourceId, ConnectDeviceName> {
    override fun logText() = "connect device '${name.name}'"
}

fun org.jooq.Record.toConnectDeviceEntity() =
    ConnectDeviceEntity(
        id = ConnectDeviceId(get(CONNECT_DEVICES.ID)!!),
        resourceId = ConnectDeviceResourceId(get(CONNECT_DEVICES.RESOURCE_ID)!!),
        name = ConnectDeviceName(get(CONNECT_DEVICES.NAME)!!),
        tenant = toTenantEntityReference(),
        publicKey = get(CONNECT_DEVICES.PUBLIC_KEY)!!,
        address = get(CONNECT_DEVICES.ADDRESS)!!,
        created = get(CONNECT_DEVICES.CREATED)!!.toInstant(),
        lastSeen = get(CONNECT_DEVICES.LAST_SEEN)?.toInstant(),
    )
