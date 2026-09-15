resource "keycloak_realm" "blcks" {
  realm   = "blcks"
  enabled = true

  # Visible brand. Rendered below the logo on the login theme and used as the
  # realm name in email bodies. (The realm id stays `blcks` as an identifier.)
  display_name      = "Solidblocks"
  display_name_html = "Solidblocks"

  # How long a sign-in lasts. Keycloak's defaults are 30 minutes idle and 10 hours
  # in total, which is a session for a browser tab. The CLI keeps its refresh token
  # on disk and refreshes it on each command (see `session.tokenSource`), so with the
  # defaults a person who does not use the CLI for half an hour has to sign in again.
  # Three days idle carries a person over a weekend, and 30 days is the longest a
  # sign-in lives without the browser. The console reads the same two values.
  sso_session_idle_timeout = "72h"
  sso_session_max_lifespan = "720h"

  # Solidblocks-branded login theme, shipped as a provider JAR in the custom Keycloak
  # image (blcks-keycloak-theme.jar). The theme is set on the realm, not on the clients:
  # a client login theme applies only to the pages that Keycloak shows in a client
  # context. The OAuth 2.0 Device Authorization Grant (RFC 8628) shows its user-code and
  # completion pages before the client is known, thus a client-only theme lets these
  # pages fall back to the built-in Keycloak theme.
  login_theme = "blcks-keycloak"

  # Solidblocks-branded HTML email theme, shipped as a provider JAR in the custom
  # Keycloak image (blcks-email-theme.jar), mirroring the login theme activation.
  email_theme = "blcks-keycloak"

  # Surface the "Forgot password?" link on the login page. The blcks login theme
  # gates the link on realm.resetPasswordAllowed and ships a styled
  # login-reset-password page, so the whole flow is branded once this is on.
  reset_password_allowed = true

  # Realm mail sink; the local stack routes to its Mailpit (which accepts plain
  # SMTP with no auth/TLS), an environment without a mail host passes "" and the
  # realm sends no mail.
  dynamic "smtp_server" {
    for_each = var.smtp_host == "" ? [] : [var.smtp_host]

    content {
      host              = smtp_server.value
      port              = var.smtp_port
      from              = var.smtp_from
      from_display_name = "Solidblocks"
      ssl               = var.smtp_ssl
      starttls          = false

      # authenticated smtp (e.g. scaleway transactional email); mailpit stays
      # auth-less with the empty default
      dynamic "auth" {
        for_each = var.smtp_user == "" ? [] : [var.smtp_user]

        content {
          username = auth.value
          password = var.smtp_password
        }
      }
    }
  }
}

resource "keycloak_openid_client" "frontend" {
  realm_id  = keycloak_realm.blcks.id
  client_id = "blcks-frontend"
  name      = "blcks frontend"
  enabled   = true

  access_type = "PUBLIC"

  standard_flow_enabled        = true
  implicit_flow_enabled        = false
  direct_access_grants_enabled = false

  pkce_code_challenge_method = "S256"

  valid_redirect_uris = var.frontend_redirect_uris

  valid_post_logout_redirect_uris = var.frontend_redirect_uris

  web_origins = var.frontend_web_origins
}

# CLI client: `blcks auth login` authenticates users via the OAuth 2.0 Device Authorization
# Grant (RFC 8628) - no redirect URIs, the CLI polls the token endpoint while the user
# approves the request in the browser.
resource "keycloak_openid_client" "cli" {
  realm_id  = keycloak_realm.blcks.id
  client_id = "blcks-cli"
  name      = "blcks cli"
  enabled   = true

  access_type = "PUBLIC"

  standard_flow_enabled        = false
  implicit_flow_enabled        = false
  direct_access_grants_enabled = false

  oauth2_device_authorization_grant_enabled = true
}

# Same group membership mapper as the frontend client, so CLI-issued tokens carry the
# tenant groups the backend derives the caller's tenant from.
resource "keycloak_openid_group_membership_protocol_mapper" "cli_groups" {
  realm_id  = keycloak_realm.blcks.id
  client_id = keycloak_openid_client.cli.id

  name       = "groups"
  claim_name = "groups"
  full_path  = true

  add_to_id_token     = true
  add_to_access_token = true
  add_to_userinfo     = true
}

# Surface group membership in the tokens so the app can derive the caller's tenant.
# `full_path = true` emits the group path (e.g. "/acme"); a single-segment path is a
# tenant reference, parsed centrally into SolidblocksPrincipal on the backend.
resource "keycloak_openid_group_membership_protocol_mapper" "frontend_groups" {
  realm_id  = keycloak_realm.blcks.id
  client_id = keycloak_openid_client.frontend.id

  name       = "groups"
  claim_name = "groups"
  full_path  = true

  add_to_id_token     = true
  add_to_access_token = true
  add_to_userinfo     = true
}
