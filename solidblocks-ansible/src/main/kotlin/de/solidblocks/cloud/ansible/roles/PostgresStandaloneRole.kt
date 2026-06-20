package de.solidblocks.cloud.ansible.roles

data class PostgresStandaloneRole(
    val id: String,
    val baseDataDir: String,
    val password: String,
    val port: Int = 5432,
    val version: Int = 18,
) : TypedRole {
    override val name = "blcks.cloud.postgres_standalone"
    override val vars: Map<String, String> =
        mapOf(
            "postgres_standalone_version" to "$version",
            "postgres_standalone_instance_id" to id,
            "postgres_standalone_base_data_dir" to baseDataDir,
            "postgres_standalone_port" to "$port",
            "postgres_standalone_superuser_password" to password,
        )
}
