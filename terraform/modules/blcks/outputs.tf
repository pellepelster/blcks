output "ipv4_address" {
  value = hcloud_server.this.ipv4_address
}

output "ipv6_address" {
  value = hcloud_server.this.ipv6_address
}

output "data_directory" {
  description = "Where the data disk is mounted on the server"
  value       = "/mnt/HC_Volume_${hcloud_volume.data.id}"
}

output "ssh_config_file" {
  description = "Use it with `ssh -F <file> <name>`"
  value       = local_file.ssh_config.filename
}

output "ansible_inventory_file" {
  description = "Has the server in the group `blcks`"
  value       = local_file.ansible_inventory.filename
}
