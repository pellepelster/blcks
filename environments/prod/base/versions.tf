terraform {
  required_version = ">= 1.5"

  backend "s3" {
    bucket  = "blcks-prod-terraform-state"
    key     = "environments/prod/terraform.tfstate"
    region  = "eu-central-1"
    encrypt = true
  }

  required_providers {
    hcloud = {
      source  = "hetznercloud/hcloud"
      version = ">= 1.53"
    }
    aws = {
      source  = "hashicorp/aws"
      version = "~> 5.0"
    }
    scaleway = {
      source = "scaleway/scaleway"
    }
  }
}

provider "hcloud" {}

provider "aws" {
  region = "eu-central-1"
}
