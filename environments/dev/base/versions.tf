terraform {
  required_version = ">= 1.5"

  backend "s3" {
    bucket  = "blcks-dev-terraform-state"
    key     = "environments/dev/terraform.tfstate"
    region  = "eu-central-1"
    encrypt = true
  }

  required_providers {
    hcloud = {
      source  = "hetznercloud/hcloud"
      version = ">= 1.53"
    }
    scaleway = {
      source = "scaleway/scaleway"
    }
  }
}

provider "hcloud" {}
