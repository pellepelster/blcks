output "smtp_host" {
  value = module.blcks_env_base.smtp_host
}

output "smtp_port" {
  value = module.blcks_env_base.smtp_port
}

output "smtp_user" {
  value = module.blcks_env_base.smtp_user
}

output "smtp_password" {
  value     = module.blcks_env_base.smtp_password
  sensitive = true
}

output "aws_region" {
  value = module.blcks_env_base.aws_region
}

output "backup_bucket" {
  value = module.blcks_env_base.backup_bucket
}

output "backup_access_key_id" {
  value = module.blcks_env_base.backup_access_key_id
}

output "backup_secret_access_key" {
  value     = module.blcks_env_base.backup_secret_access_key
  sensitive = true
}

output "keycloak_repository_url" {
  value = module.blcks_env_base.keycloak_repository_url
}

output "controller_repository_url" {
  value = module.blcks_env_base.controller_repository_url
}

output "server_access_key_id" {
  value = module.blcks_env_base.server_access_key_id
}

output "server_secret_access_key" {
  value     = module.blcks_env_base.server_secret_access_key
  sensitive = true
}

# The secrets of the environment, which the instance stack reads from here and writes
# into the ansible inventory; see the base module's secrets.tf.

output "databases" {
  value = module.blcks_env_base.databases
}

output "postgres_superuser_password" {
  value     = module.blcks_env_base.postgres_superuser_password
  sensitive = true
}

output "database_passwords" {
  value     = module.blcks_env_base.database_passwords
  sensitive = true
}

output "controller_admin_token" {
  value     = module.blcks_env_base.controller_admin_token
  sensitive = true
}

output "controller_secret_key" {
  value     = module.blcks_env_base.controller_secret_key
  sensitive = true
}

output "keycloak_admin_password" {
  value     = module.blcks_env_base.keycloak_admin_password
  sensitive = true
}

output "pgbackrest_cipher_pass" {
  value     = module.blcks_env_base.pgbackrest_cipher_pass
  sensitive = true
}

output "restic_password" {
  value     = module.blcks_env_base.restic_password
  sensitive = true
}

output "victorialogs_search_password" {
  value     = module.blcks_env_base.victorialogs_search_password
  sensitive = true
}

output "victorialogs_ingest_password" {
  value     = module.blcks_env_base.victorialogs_ingest_password
  sensitive = true
}

output "victorialogs_signing_key" {
  value     = module.blcks_env_base.victorialogs_signing_key
  sensitive = true
}

output "victorialogs_signing_public_key" {
  value = module.blcks_env_base.victorialogs_signing_public_key
}
