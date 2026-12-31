# The production environment, see `mise run env:prod:deploy`. Needs the API token of the Hetzner project in
# HCLOUD_TOKEN.
terraform {
  required_version = ">= 1.9"

  required_providers {
    hcloud = {
      source  = "hetznercloud/hcloud"
      version = "~> 1.60"
    }
  }
}

provider "hcloud" {}

locals {
  zone      = "pelle.io"
  subdomain = "blcks"
}

module "blcks" {
  source = "../modules/blcks"

  name             = "blcks-prod"
  output_directory = "${path.module}/output"
}

# The zone has to exist. It has a wildcard for another server, which these records replace for this name.
resource "hcloud_zone_rrset" "ipv4" {
  zone = local.zone
  name = local.subdomain
  type = "A"
  ttl  = 60

  records = [
    { value = module.blcks.ipv4_address },
  ]
}

resource "hcloud_zone_rrset" "ipv6" {
  zone = local.zone
  name = local.subdomain
  type = "AAAA"
  ttl  = 60

  records = [
    { value = module.blcks.ipv6_address },
  ]
}

output "domain" {
  value = "${local.subdomain}.${local.zone}"
}

output "ipv4_address" {
  value = module.blcks.ipv4_address
}

output "data_directory" {
  value = module.blcks.data_directory
}

output "ssh_command" {
  value = "ssh -F ${module.blcks.ssh_config_file} blcks-prod"
}
