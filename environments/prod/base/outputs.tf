output "ipv4_address" {
  value = module.blcks_prod.ipv4_address
}

output "volume_device" {
  value = module.blcks_prod.volume_device
}

output "backup_bucket" {
  value = module.blcks_prod_base.backup_bucket
}

output "ssh_config_file" {
  value = module.blcks_prod.ssh_config_file
}

output "ansible_inventory_file" {
  value = module.blcks_prod.ansible_inventory_file
}

output "database_passwords" {
  value     = module.blcks_prod_base.database_passwords
  sensitive = true
}

output "keycloak_repository_url" {
  value = module.blcks_prod_base.keycloak_repository_url
}

output "controller_repository_url" {
  value = module.blcks_prod_base.controller_repository_url
}

output "keycloak_admin_password" {
  value     = module.blcks_prod_base.keycloak_admin_password
  sensitive = true
}

output "smtp_host" {
  value = module.blcks_prod_base.smtp_host
}

output "smtp_port" {
  value = module.blcks_prod_base.smtp_port
}

output "smtp_user" {
  value = module.blcks_prod_base.smtp_user
}

output "smtp_password" {
  value     = module.blcks_prod_base.smtp_password
  sensitive = true
}

output "controller_admin_token" {
  value     = module.blcks_prod_base.controller_admin_token
  sensitive = true
}

output "logs_ipv4_address" {
  value = module.blcks_prod.logs_ipv4_address
}

output "logs_private_ipv4" {
  value = module.blcks_prod.logs_private_ipv4
}

output "victorialogs_url" {
  value = module.blcks_prod.victorialogs_url
}

output "victorialogs_search_password" {
  value     = module.blcks_prod_base.victorialogs_search_password
  sensitive = true
}

output "victorialogs_signing_key" {
  value     = module.blcks_prod_base.victorialogs_signing_key
  sensitive = true
}

output "victorialogs_ingest_password" {
  value     = module.blcks_prod_base.victorialogs_ingest_password
  sensitive = true
}
