# The environment's private network. The servers reach each other over it, and
# services that must not be public bind their private address instead of relying
# on a firewall: hcloud firewalls filter the public interface only and never see
# traffic inside this network.
resource "hcloud_network" "this" {
  name     = "blcks-${var.name}"
  ip_range = var.network_ip_range
  labels   = var.labels
}

resource "hcloud_network_subnet" "this" {
  network_id   = hcloud_network.this.id
  type         = "cloud"
  network_zone = var.network_zone
  ip_range     = var.network_subnet_ip_range
}

locals {
  # Fixed addresses rather than whatever the subnet hands out: they end up in DNS
  # and in the services' bind addresses, so they have to survive a server being
  # replaced. The subnet's first address is its gateway, so the servers start
  # further in.
  controller_private_ipv4 = cidrhost(var.network_subnet_ip_range, 10)
  logs_private_ipv4       = cidrhost(var.network_subnet_ip_range, 11)
}
