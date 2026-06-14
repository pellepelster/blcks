resource "postgresql_role" "keycloak" {
  name     = "keycloak"
  login    = true
  password = "keycloak-password"
}

resource "postgresql_database" "keycloak" {
  name  = "keycloak"
  owner = postgresql_role.keycloak.name
}

# Application database for the blcks backend (jOOQ/Liquibase). Owned by the
# bootstrap `postgres` superuser the provider connects as; the backend connects
# with the same credentials (see solidblocks-backend/application.properties).
resource "postgresql_database" "blcks" {
  name  = "blcks"
  owner = "postgres"
}
