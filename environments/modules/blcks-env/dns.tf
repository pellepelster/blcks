# DNS for the environment, hosted in Hetzner DNS (part of the hcloud provider).
# The wildcard covers every name derived from the root domain (api.<domain>,
# s3.<domain>, idp.<domain>, <page>.<tenant>.<domain>).
data "hcloud_zone" "this" {
  count = var.dns_zone == "" ? 0 : 1
  name  = var.dns_zone
}

locals {
  dns_names = var.dns_zone == "" ? [] : ["@", "*"]
}

resource "hcloud_zone_rrset" "ipv4" {
  for_each = toset(local.dns_names)

  zone = data.hcloud_zone.this[0].id
  name = each.value
  type = "A"
  ttl  = var.dns_ttl

  records = [{
    value = hcloud_primary_ip.ipv4.ip_address
  }]
}

resource "hcloud_zone_rrset" "ipv6" {
  for_each = toset(local.dns_names)

  zone = data.hcloud_zone.this[0].id
  name = each.value
  type = "AAAA"
  ttl  = var.dns_ttl

  records = [{
    # hcloud hands out a /64; the server answers on ::1 of that network
    value = cidrhost(hcloud_primary_ip.ipv6.ip_network, 1)
  }]
}
