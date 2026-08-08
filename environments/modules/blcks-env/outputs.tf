output "server_id" {
  description = "Id of the environment's server."
  value       = hcloud_server.blcks.id
}

output "ipv4_address" {
  description = "Public IPv4 address of the environment's server."
  value       = hcloud_server.blcks.ipv4_address
}

output "volume_id" {
  description = "Id of the environment's data volume."
  value       = hcloud_volume.data.id
}

output "volume_device" {
  description = "Device path the data volume is attached under."
  value       = hcloud_volume.data.linux_device
}

output "ipv6_address" {
  description = "Public IPv6 address of the environment's server."
  value       = hcloud_server.blcks.ipv6_address
}

output "ssh_config_file" {
  description = "ssh config connecting to the environment (`ssh -F <file> <name>`)."
  value       = local_file.ssh_config.filename
}

output "backup_bucket" {
  description = "Bucket the database backups are written to."
  value       = aws_s3_bucket.backup.bucket
}

output "backup_user" {
  description = "IAM user the server writes its backups with."
  value       = aws_iam_user.backup.name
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
