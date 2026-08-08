package de.solidblocks.cloud.ansible.roles

import de.solidblocks.pki.CertificateWithKey

data class PgbackrestS3Config(
    val bucket: String,
    val key: String,
    val keySecret: String,
    // The repository is always encrypted. The passphrase belongs to the
    // repository, not the host: restoring on a replacement host needs the same
    // one, and changing it makes the existing backups unreadable.
    val cipherPass: String,
    val region: String = "eu-central-1",
    // AWS rejects the global s3.amazonaws.com endpoint for buckets outside
    // us-east-1 with a 307 redirect, so default to the region's endpoint.
    val endpoint: String = "s3.$region.amazonaws.com",
    val uriStyle: String = "host",
    // Left unset the role derives /pgbackrest/<instance id>/<version>, which
    // keeps instances sharing a bucket from writing into the same repository.
    val repoPath: String? = null,
    val retentionFull: Int = 2,
    val fullOnCalendar: String = "*-*-* 02:00:00",
    val incrOnCalendar: String = "*-*-* *:30:00",
)

data class PostgresStandaloneRole(
    val id: String,
    val baseDataDir: String,
    val password: String,
    val port: Int = 5432,
    val version: Int = 18,
    val pgbackrest: PgbackrestS3Config? = null,
    // When set, TLS is enabled and remote connections must use it.
    val serverCertificate: CertificateWithKey? = null,
    // PEM CA certificate; when set, remote connections must present a client
    // certificate signed by this CA. Requires serverCertificate.
    val clientCaCertificate: String? = null,
) : TypedRole {
    init {
        require(clientCaCertificate == null || serverCertificate != null) {
            "clientCaCertificate requires a serverCertificate, TLS cannot be enabled without one"
        }
    }

    override val name = "blcks.cloud.postgres_standalone"
    override val vars: Map<String, String> =
        buildMap {
            put("postgres_standalone_version", "$version")
            put("postgres_standalone_instance_id", id)
            put("postgres_standalone_base_data_dir", baseDataDir)
            put("postgres_standalone_port", "$port")
            put("postgres_standalone_superuser_password", password)
            serverCertificate?.let {
                put("postgres_standalone_server_certificate", it.certificatePem)
                put("postgres_standalone_server_certificate_key", it.privateKeyPem)
            }
            clientCaCertificate?.let {
                put("postgres_standalone_client_ca_certificate", it)
            }
            pgbackrest?.let {
                put("postgres_standalone_pgbackrest_enabled", "true")
                put("postgres_standalone_pgbackrest_s3_bucket", it.bucket)
                put("postgres_standalone_pgbackrest_s3_key", it.key)
                put("postgres_standalone_pgbackrest_s3_key_secret", it.keySecret)
                put("postgres_standalone_pgbackrest_cipher_pass", it.cipherPass)
                put("postgres_standalone_pgbackrest_s3_region", it.region)
                put("postgres_standalone_pgbackrest_s3_endpoint", it.endpoint)
                put("postgres_standalone_pgbackrest_s3_uri_style", it.uriStyle)
                it.repoPath?.let { repoPath ->
                    put("postgres_standalone_pgbackrest_repo_path", repoPath)
                }
                put("postgres_standalone_pgbackrest_retention_full", "${it.retentionFull}")
                put("postgres_standalone_pgbackrest_full_on_calendar", it.fullOnCalendar)
                put("postgres_standalone_pgbackrest_incr_on_calendar", it.incrOnCalendar)
            }
        }
}
