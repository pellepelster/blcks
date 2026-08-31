package de.solidblocks.cloud.controller.service.model

/**
 * One port a service exports to a connect tunnel, as its own [de.solidblocks.cloud.controller.service.ServiceManager]
 * names it. Which ports a service has is the type's business and nothing else's, so connect asks
 * the manager rather than knowing anything about postgres or spring itself.
 *
 * [name] is what a person selects on the command line, so it is a word rather than a number:
 * `--port admin` says which port even when nobody remembers that admin is 9090. It is a fixed
 * vocabulary per service type, like the id of a link variable group, and not an entity name.
 *
 * The list is what a client is *shown*, not what it is held to. A tunnel reaches the machine, so
 * a device can dial whatever else listens there; enforcing the list would take a firewall rule on
 * the wireguard interface, built from these same ports.
 */
data class ServiceConnectPort(
    val name: String,
    val port: Int,
    val title: String,
    val description: String,
)
