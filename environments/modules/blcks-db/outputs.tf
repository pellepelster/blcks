output "keycloak_database" {
  value       = postgresql_database.keycloak.name
}

output "keycloak_username" {
  value       = postgresql_role.keycloak.name
}
