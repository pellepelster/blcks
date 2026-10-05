package de.solidblocks.provisioner.postgresql

import de.solidblocks.cloud.api.resources.BaseResourceLookup
import de.solidblocks.cloud.api.resources.ServerResourceRuntime
import de.solidblocks.core.lookup.SecretLookup

class PostgresqlInstance(
    val server: BaseResourceLookup<out ServerResourceRuntime>,
    val sshPrivateKey: SecretLookup<*>,
    val sshHostPublicKey: SecretLookup<*>,
    val superUser: String,
    val superUserPassword: SecretLookup<*>,
    val port: Int = DEFAULT_PORT,
) {
    fun logText() = "postgresql instance on ${server.logText()}"

    companion object {
        const val DEFAULT_PORT = 5432

        const val MAINTENANCE_DATABASE = "postgres"
    }
}
