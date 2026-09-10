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
