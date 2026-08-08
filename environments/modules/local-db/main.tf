resource "postgresql_role" "keycloak" {
  name     = "keycloak"
  login    = true
  password = "keycloak-password"
}

resource "postgresql_database" "keycloak" {
  name  = "keycloak"
  owner = postgresql_role.keycloak.name
}

resource "postgresql_database" "blcks" {
  name  = "blcks"
  owner = "postgres"
}
