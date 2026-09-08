output "ipv4_address" {
  description = "Public IPv4 address of the environment's server."
  value       = hcloud_primary_ip.ipv4.ip_address
}

output "volume_device" {
  description = "Device path the data volume is attached under."
  value       = hcloud_volume.data.linux_device
}

output "ssh_config_file" {
  description = "ssh config connecting to the environment (`ssh -F <file> <name>`)."
  value       = local_file.ssh_config.filename
}

output "backup_bucket" {
  description = "Bucket the database backups are written to."
  value       = aws_s3_bucket.backup.bucket
}

output "ansible_inventory_file" {
  description = "Ansible inventory for the environment."
  value       = local_sensitive_file.ansible_inventory.filename
}

output "database_passwords" {
  description = "Passwords of the application database owner roles, keyed by role name."
  value       = { for name, password in random_password.database : name => password.result }
  sensitive   = true
}

output "keycloak_repository_url" {
  description = "ECR repository the environment's Keycloak image is pushed to and pulled from."
  value       = aws_ecr_repository.keycloak.repository_url
}

output "controller_repository_url" {
  description = "ECR repository the environment's controller image is pushed to and pulled from."
  value       = aws_ecr_repository.controller.repository_url
}

output "keycloak_admin_password" {
  description = "Keycloak bootstrap admin password, consumed by the config stack's keycloak provider"
  value       = random_password.keycloak_admin.result
  sensitive   = true
}

output "controller_admin_token" {
  description = "Admin API token of the deployed controller, for the admin CLI"
  value       = random_password.controller_admin_token.result
  sensitive   = true
}

output "logs_ipv4_address" {
  description = "Public IPv4 address of the environment's logs server."
  value       = hcloud_primary_ip.logs_ipv4.ip_address
}

output "logs_private_ipv4" {
  description = "Private IPv4 address VictoriaLogs is reachable at inside the environment."
  value       = local.logs_private_ipv4
}

output "victorialogs_url" {
  description = "Base url the log store is reached at, over tls, by the controller and every shipper."
  value       = local.victorialogs_url
}

output "victorialogs_search_password" {
  description = "Password of the VictoriaLogs 'controller' account, which may query logs."
  value       = random_password.victorialogs_search.result
  sensitive   = true
}

output "victorialogs_signing_key" {
  description = "PKCS#8 private key the controller signs the machines' log write tokens with."
  value       = tls_private_key.victorialogs_signing.private_key_pem_pkcs8
  sensitive   = true
}

output "victorialogs_ingest_password" {
  description = "Password of the VictoriaLogs 'ingestion' account, which may ship logs."
  value       = random_password.victorialogs_ingest.result
  sensitive   = true
}
