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

# The servers' private addresses, published under the "internal" label so both
# sides address each other by name. The addresses only route inside the
# environment's private network. No AAAA: hcloud private networks are IPv4 only.
#
# Note that these records create the node "internal.<zone>", below which the
# wildcard above no longer answers - so "internal" is not available as a tenant
# name.
locals {
  internal_dns_records = var.dns_zone == "" ? {} : {
    "controller.internal" = local.controller_private_ipv4
    "logs.internal"       = local.logs_private_ipv4
  }
}

resource "hcloud_zone_rrset" "internal_ipv4" {
  for_each = local.internal_dns_records

  zone = data.hcloud_zone.this[0].id
  name = each.key
  type = "A"
  ttl  = var.dns_ttl

  records = [{
    value = each.value
  }]
}
