output "realm" {
  value = keycloak_realm.blcks.realm
}

output "frontend_client_id" {
  value = keycloak_openid_client.frontend.client_id
}
