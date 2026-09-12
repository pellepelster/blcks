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

output "ansible_inventory_file" {
  description = "Ansible inventory for the environment."
  value       = local_sensitive_file.ansible_inventory.filename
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

