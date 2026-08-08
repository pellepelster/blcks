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
      version = "~> 1.48"
    }
    aws = {
      source  = "hashicorp/aws"
      version = "~> 5.0"
    }
    hetznerdns = {
      source  = "germanbrew/hetznerdns"
      version = "~> 3.0"
    }
  }
}

provider "hcloud" {}

provider "aws" {
  region = "eu-central-1"
}

# reads the token from HETZNER_DNS_API_TOKEN (injected from pass by the mise task)
provider "hetznerdns" {}

