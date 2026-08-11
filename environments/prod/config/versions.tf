terraform {
  required_version = ">= 1.5"

  backend "s3" {
    bucket  = "blcks-prod-terraform-state"
    key     = "environments/prod/config/terraform.tfstate"
    region  = "eu-central-1"
    encrypt = true
  }

  required_providers {
    keycloak = {
      source  = "keycloak/keycloak"
      version = "~> 5.0"
    }
  }
}
