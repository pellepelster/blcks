# DNS for the environment, hosted in Hetzner DNS. The wildcard covers every name
# derived from the root domain (api.<domain>, s3.<domain>, <page>.<tenant>.<domain>).
data "hetznerdns_zone" "this" {
  count = var.dns_zone == "" ? 0 : 1
  name  = var.dns_zone
}

locals {
  dns_names = var.dns_zone == "" ? [] : ["@", "*"]
}

resource "hetznerdns_record" "ipv4" {
  for_each = toset(local.dns_names)

  zone_id = data.hetznerdns_zone.this[0].id
  name    = each.value
  type    = "A"
  value   = hcloud_server.blcks.ipv4_address
  ttl     = var.dns_ttl
}

resource "hetznerdns_record" "ipv6" {
  for_each = toset(local.dns_names)

  zone_id = data.hetznerdns_zone.this[0].id
  name    = each.value
  type    = "AAAA"
  # hcloud hands out a /64; the server itself answers on ::1 of that network
  value = cidrhost(hcloud_server.blcks.ipv6_network, 1)
  ttl   = var.dns_ttl
}
