package de.solidblocks.provisioner.postgresql

import de.solidblocks.cloud.api.Error
import de.solidblocks.cloud.api.ProvisionerLookupContext
import de.solidblocks.cloud.api.Result
import de.solidblocks.cloud.api.Success
import de.solidblocks.ssh.HostVerification
import de.solidblocks.ssh.SSHClient
import de.solidblocks.ssh.SSHKeyUtils
import org.springframework.stereotype.Component
import java.sql.Connection
import java.sql.DriverManager

/**
 * Reaches the cluster through an ssh tunnel to the machine it runs on and connects to the forwarded
 * port, which to the cluster is local: the role's `pg_hba.conf` takes a password from `127.0.0.1`
 * without tls or a client certificate, while everything over the network needs both. So the tunnel
 * is both the route to a machine and the one way in that needs no certificate.
 */
@Component
class SshTunnelPostgresqlConnections : PostgresqlConnections {
    override suspend fun <T> connect(
        instance: PostgresqlInstance,
        context: ProvisionerLookupContext,
        user: String,
        password: String,
        database: String,
        block: (Connection) -> T,
    ): Result<T> {
        val server = context.lookup(instance.server) ?: return Error("${instance.server.logText()} not found")
        val address = server.ipAddress ?: return Error("${instance.server.logText()} has no ip address")
        val privateKey = context.lookup(instance.sshPrivateKey) ?: return Error("${instance.sshPrivateKey.logText()} not found")
        val hostPublicKey =
            context.lookup(instance.sshHostPublicKey)
                ?: return Error("${instance.sshHostPublicKey.logText()} not found")

        return try {
            SSHClient(
                address,
                SSHKeyUtils.loadKey(privateKey.value),
                HostVerification.Pinned(hostPublicKey.value),
                username = server.sshUser,
                port = server.sshPort,
            ).use { ssh ->
                ssh.portForward(instance.port) { localPort ->
                    if (localPort == null) {
                        Error("could not forward port ${instance.port} of ${instance.logText()}")
                    } else {
                        connect(localPort, user, password, database, block)
                    }
                }
            }
        } catch (e: Exception) {
            Error(e.message ?: "could not reach ${instance.logText()}", e)
        }
    }

    private fun <T> connect(
        localPort: Int,
        user: String,
        password: String,
        database: String,
        block: (Connection) -> T,
    ): Result<T> =
        try {
            DriverManager
                .getConnection("jdbc:postgresql://localhost:$localPort/$database", user, password)
                .use { Success(block(it)) }
        } catch (e: Exception) {
            Error(e.message ?: "could not connect to database '$database' as '$user'", e)
        }
}
