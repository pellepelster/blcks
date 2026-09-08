package de.solidblocks.provisioner.postgresql

import de.solidblocks.cloud.api.resources.BaseResourceLookup
import de.solidblocks.cloud.api.resources.ServerResourceRuntime
import de.solidblocks.core.lookup.SecretLookup

/**
 * The cluster a database, a role or a grant is created in: the machine it runs on, the key that
 * opens the machine, and the superuser to work as. The three resources point at one of these rather
 * than repeat its parts, because a database is a database in a cluster.
 *
 * [server] is a lookup rather than a provider's server type, like `AnsibleRoles` takes one: all
 * that is needed is the address its runtime reports. [sshPrivateKey] comes with the instance,
 * because which key opens a machine follows from how it was created.
 */
class PostgresqlInstance(
    val server: BaseResourceLookup<out ServerResourceRuntime>,
    val sshPrivateKey: SecretLookup<*>,
    /** The identity the machine answers with, pinned by the tunnel that reaches the cluster. */
    val sshHostPublicKey: SecretLookup<*>,
    val superUser: String,
    val superUserPassword: SecretLookup<*>,
    val port: Int = DEFAULT_PORT,
) {
    fun logText() = "postgresql instance on ${server.logText()}"

    companion object {
        const val DEFAULT_PORT = 5432

        /** The database every cluster has, which is where a database or a role is created from. */
        const val MAINTENANCE_DATABASE = "postgres"
    }
}
