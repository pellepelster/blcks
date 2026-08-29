package de.solidblocks.cloud.ansible.roles

/**
 * Runs the Prometheus exporter for one PostgreSQL instance, which a shipper on the same machine
 * scrapes - the exporter answers on the loopback and sends nothing anywhere itself.
 *
 * [dsn] is a credential: the role writes it where only the account the exporter runs as can read
 * it.
 */
data class PostgresExporterRole(
    val dsn: String,
    val port: Int = DEFAULT_PORT,
) : TypedRole {
    init {
        require(dsn.isNotBlank()) { "dsn must not be blank" }
        require(port in 1..MAX_PORT) { "port must be a port, got $port" }
    }

    override val name = "blcks.cloud.postgres_exporter"

    override val vars: Map<String, String> =
        mapOf(
            "postgres_exporter_dsn" to dsn,
            "postgres_exporter_port" to port.toString(),
        )

    /** Where the exporter's metrics are read from, for whoever scrapes it. */
    val metricsUrl = "http://localhost:$port/metrics"

    companion object {
        /** What the exporter's own package listens on. */
        const val DEFAULT_PORT = 9187

        private const val MAX_PORT = 65535
    }
}
