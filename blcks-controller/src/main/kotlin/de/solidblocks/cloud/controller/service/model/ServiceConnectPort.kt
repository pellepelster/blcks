package de.solidblocks.cloud.controller.service.model

/**
 * One port a service exports to a connect tunnel, as its own
 * [de.solidblocks.cloud.controller.service.ServiceManager] names it. Which ports a service has is
 * the type's business, so connect asks the manager.
 *
 * [name] is what a person selects on the command line, so it is a word: `--port admin` works
 * without knowing that admin is 9090. It is a fixed vocabulary per type, not an entity name.
 *
 * The list is what a client is shown, not what it is held to: a tunnel reaches the server, so a
 * device can dial whatever else listens there. Enforcing it would need a firewall rule.
 */
data class ServiceConnectPort(
    val name: String,
    val port: Int,
    val title: String,
    val description: String,
)
