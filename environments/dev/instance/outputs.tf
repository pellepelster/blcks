output "ipv4_address" {
  value = module.blcks_env_instance.ipv4_address
}

output "volume_device" {
  value = module.blcks_env_instance.volume_device
}

output "ssh_config_file" {
  value = module.blcks_env_instance.ssh_config_file
}

output "ansible_inventory_file" {
  value = module.blcks_env_instance.ansible_inventory_file
}

output "database_passwords" {
  value     = module.blcks_env_instance.database_passwords
  sensitive = true
}

output "keycloak_admin_password" {
  value     = module.blcks_env_instance.keycloak_admin_password
  sensitive = true
}

output "controller_admin_token" {
  value     = module.blcks_env_instance.controller_admin_token
  sensitive = true
}

output "logs_ipv4_address" {
  value = module.blcks_env_instance.logs_ipv4_address
}

output "logs_private_ipv4" {
  value = module.blcks_env_instance.logs_private_ipv4
}

output "victorialogs_url" {
  value = module.blcks_env_instance.victorialogs_url
}

output "victorialogs_search_password" {
  value     = module.blcks_env_instance.victorialogs_search_password
  sensitive = true
}

output "victorialogs_signing_key" {
  value     = module.blcks_env_instance.victorialogs_signing_key
  sensitive = true
}

output "victorialogs_ingest_password" {
  value     = module.blcks_env_instance.victorialogs_ingest_password
  sensitive = true
}
