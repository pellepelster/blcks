terraform {
  required_version = ">= 1.5"

  required_providers {
    keycloak = {
      source  = "keycloak/keycloak"
      version = "~> 5.0"
    }
  }
}

provider "keycloak" {
  url       = "http://localhost:8081"
  client_id = "admin-cli"
  username  = "admin"
  password  = "admin"
}

module "blcks-keycloak" {
  source = "../../modules/blcks-keycloak"
}
