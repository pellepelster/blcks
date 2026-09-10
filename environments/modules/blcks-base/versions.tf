terraform {
  required_version = ">= 1.9.0"

  required_providers {
    scaleway = {
      source = "scaleway/scaleway"
    }
    hcloud = {
      source  = "hetznercloud/hcloud"
      version = ">= 1.63.0"
    }
  }
}
