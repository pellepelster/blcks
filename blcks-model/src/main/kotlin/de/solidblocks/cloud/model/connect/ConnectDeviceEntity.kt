package de.solidblocks.cloud.model.connect

import de.solidblocks.base.entities.ConnectDeviceId
import de.solidblocks.base.entities.ConnectDeviceName
import de.solidblocks.base.entities.ConnectDeviceResourceId
import de.solidblocks.base.entities.NamedResourceEntity
import de.solidblocks.cloud.model.db.tables.references.CONNECT_DEVICES
import de.solidblocks.cloud.model.references.TenantEntityReference
import de.solidblocks.cloud.model.tenants.toTenantEntityReference
import java.time.Instant

data class ConnectDeviceEntity(
    override val id: ConnectDeviceId,
    override val resourceId: ConnectDeviceResourceId,
    override val name: ConnectDeviceName,
    val tenant: TenantEntityReference,
    val publicKey: String,
    val address: String,
    val created: Instant,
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
