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

module "blcks" {
  source = "../modules/blcks"

  name             = "blcks-prod"
  output_directory = "${path.module}/output"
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
