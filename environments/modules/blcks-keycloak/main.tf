resource "keycloak_realm" "blcks" {
  realm   = "blcks"
  enabled = true

  # Route all realm mail to the local Mailpit sink (docker-compose.core.yml).
  # `mailpit` resolves on the shared `blcks-local` network; Mailpit accepts
  # plain SMTP on 1025 with no auth/TLS.
  smtp_server {
    host              = "mailpit"
    port              = "1025"
    from              = "no-reply@blcks.local"
    from_display_name = "blcks"
    ssl               = false
    starttls          = false
  }
}

resource "keycloak_openid_client" "frontend" {
  realm_id  = keycloak_realm.blcks.id
  client_id = "blcks-frontend"
  name      = "blcks frontend"
  enabled   = true

  access_type = "PUBLIC"

  # Use the custom blcks login theme baked into the Keycloak image.
  login_theme = "blcks-keycloak"

  standard_flow_enabled        = true
  implicit_flow_enabled        = false
  direct_access_grants_enabled = false

  pkce_code_challenge_method = "S256"

  valid_redirect_uris = [
    "http://localhost:4200/*",
  ]

  valid_post_logout_redirect_uris = [
    "http://localhost:4200/*",
  ]

  web_origins = [
    "http://localhost:4200",
  ]
}
