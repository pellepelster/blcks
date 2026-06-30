terraform {
  required_version = ">= 1.5"

  required_providers {
    postgresql = {
      source  = "cyrilgdn/postgresql"
      version = "~> 1.22"
    }
  }
}

provider "postgresql" {
  host     = "localhost"
  port     = 5432
  username = "postgres"
  password = "postgres"
  sslmode  = "disable"
}

module "blcks-db" {
  source = "../../modules/blcks-db"
}

resource "postgresql_database" "generate" {
  name  = "jooq"
  owner = "postgres"
}

resource "postgresql_database" "test" {
  name  = "test"
  owner = "postgres"
}
