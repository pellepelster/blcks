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

# The logs server's private address, published under the "internal" label so the
# controller side addresses it by name. The address only routes inside the
# environment's private network. No AAAA: hcloud private networks are IPv4 only.
#
# Note that these records create the node "internal.<zone>", below which the
# wildcard above no longer answers - so "internal" is not available as a tenant
# name.
locals {
  internal_dns_records = var.dns_zone == "" ? {} : {
    "logs.internal" = local.logs_private_ipv4
  }

  # the log store's public name, what its certificate is issued for; the bare
  # address stands in without a zone, with a certificate from caddy's own ca
  logs_hostname    = var.dns_zone == "" ? hcloud_primary_ip.logs_ipv4.ip_address : "logs.${var.dns_zone}"
  victorialogs_url = "https://${local.logs_hostname}:9428"
}

# The logs server's public address under its own name, outside the wildcard:
# the platform's machines ship their logs here over tls, from wherever they are.
resource "hcloud_zone_rrset" "logs_ipv4" {
  count = var.dns_zone == "" ? 0 : 1

  zone = data.hcloud_zone.this[0].id
  name = "logs"
  type = "A"
  ttl  = var.dns_ttl

  records = [{
    value = hcloud_primary_ip.logs_ipv4.ip_address
  }]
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
