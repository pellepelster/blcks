resource "keycloak_realm" "blcks" {
  realm   = "blcks"
  enabled = true

  # Visible brand. Rendered below the logo on the login theme and used as the
  # realm name in email bodies. (The realm id stays `blcks` as an identifier.)
  display_name      = "Solidblocks"
  display_name_html = "Solidblocks"

  # The login pages and the emails in the two languages of the console. The login theme holds
  # the texts (blcks-keycloak-theme/src/login/i18n.ts), the email theme holds one messages file
  # for each language. The console asks for the language of the reader when it opens the login,
  # and a registration stores it on the user as `locale`, which selects the language of the
  # emails. English for everyone else.
  internationalization {
    supported_locales = ["en", "de"]
    default_locale    = "en"
  }

  # How long a sign-in lasts. Keycloak binds every refresh token to the user's SSO
  # session, and a client can shorten its share of that session but never outlive it,
  # so one pair of values would have to serve the console and the CLI alike. The two
  # want different things: the console is a browser tab, the CLI keeps its refresh
  # token on disk and refreshes it on each command (see `session.tokenSource`).
  #
  # The SSO session is therefore the console's, and the CLI signs in with the
  # `offline_access` scope, which puts its refresh token into an offline session
  # with lifetimes of its own. An offline session does not end with the browser's,
  # survives a keycloak restart, and is what `blcks-cli auth logout` revokes.
  sso_session_idle_timeout = var.console_session_idle_timeout
  sso_session_max_lifespan = var.console_session_max_lifespan

  offline_session_idle_timeout         = var.cli_session_idle_timeout
  offline_session_max_lifespan_enabled = true
  offline_session_max_lifespan         = var.cli_session_max_lifespan

  # How long the link of a registration or a password reset works. Keycloak's own default is
  # five minutes, which is shorter than a person takes to read the email, leave the desk and
  # come back - and an expired link sends them to the error page with nothing to do but ask
  # for the email again. The link is single use and names one account, so an hour costs little.
  action_token_generated_by_user_lifespan = var.action_token_lifespan

  # Each refresh gives a new refresh token and ends the token that it used. When a person
  # uses a copy of a spent refresh token, keycloak (26.4) refuses it and also ends the
  # client session, thus the next refresh of the owner fails too. Console tabs are safe:
  # each tab refreshes its own token chain. The CLI saves the new token after each refresh
  # (see `session.tokenSource`), and keycloak-js keeps it in memory. Two CLI commands that
  # refresh the same token at the same time end the CLI session.
  revoke_refresh_token    = true
  refresh_token_max_reuse = 0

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

  # Keycloak checks the policy each time a password is set: in the UPDATE_PASSWORD required
  # action of a registration, in a password reset, and on an admin create. The username is
  # the email address, thus `notUsername` and `notEmail` refuse the same value. Keep the
  # length the same as `RegistrationService.MIN_PASSWORD_LENGTH`.
  password_policy = "length(12) and notUsername and notEmail"

  # Lock an account for a time after repeated failed sign-ins. The lock applies to every
  # flow of the realm: browser, device grant and password grant. The lock is temporary:
  # a permanent lock lets any person who knows an email address disable that account.
  security_defenses {
    brute_force_detection {
      permanent_lockout                = false
      max_login_failures               = 10
      wait_increment_seconds           = 60
      max_failure_wait_seconds         = 900
      failure_reset_time_seconds       = 43200
      quick_login_check_milli_seconds  = 1000
      minimum_quick_login_wait_seconds = 60
    }
  }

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

# Keep a record of sign-ins, failed sign-ins, password resets and the admin API writes of
# the controller. Keycloak keeps the events in its database, and the admin console shows
# them (`mise env:<env>:keycloak:tunnel`). Admin events do not keep the request body,
# because it can contain an email address.
#
# The resource owns the listener list. `jboss-logging` is the Keycloak default. Provider
# 5.9.0 does not send an empty list, thus `[]` does not remove the listener and the plan
# always shows a change.
resource "keycloak_realm_events" "blcks" {
  realm_id = keycloak_realm.blcks.id

  events_enabled    = true
  events_expiration = var.events_expiration

  # Provider 5.9.0 cannot set an expiration for admin events. They are few: the
  # controller writes only when a tenant or a user changes.
  admin_events_enabled         = true
  admin_events_details_enabled = false

  events_listeners = ["jboss-logging"]
}

resource "keycloak_openid_client" "frontend" {
  realm_id  = keycloak_realm.blcks.id
  client_id = "blcks-frontend"
  name      = "Solidblocks"
  enabled   = true

  access_type = "PUBLIC"

  standard_flow_enabled        = true
  implicit_flow_enabled        = false
  direct_access_grants_enabled = false

  pkce_code_challenge_method = "S256"

  valid_redirect_uris = var.frontend_redirect_uris

  valid_post_logout_redirect_uris = var.frontend_redirect_uris

  web_origins = var.frontend_web_origins

  # Where the login pages send a reader back to, such as the "Back to Solidblocks" button of the
  # error page. Without it an error in a console login offered no way forward.
  base_url = var.console_url
  root_url = var.console_url
}

# Keycloak creates the public `admin-cli` client in each realm, with the password grant on.
# In this realm it lets a person try passwords on the token endpoint without a browser.
# No blcks component uses it: the controller and terraform sign in to `admin-cli` of the
# `master` realm, which is a different client. `import` takes the existing client into
# the state; `terraform destroy` does not delete it.
resource "keycloak_openid_client" "admin_cli" {
  realm_id  = keycloak_realm.blcks.id
  client_id = "admin-cli"
  import    = true

  enabled     = false
  access_type = "PUBLIC"

  standard_flow_enabled        = false
  implicit_flow_enabled        = false
  direct_access_grants_enabled = false

  # On import, the provider (5.9.0) keeps each `false` value of the existing client, and
  # sets `enabled` and `direct_access_grants_enabled` only on the next apply. A `true`
  # value is kept on import. Keycloak refuses the password grant for a client that
  # requires consent, before it checks the password. Thus the first apply closes the grant.
  consent_required = true
}

# CLI client: `blcks-cli auth login` authenticates users via the OAuth 2.0 Device Authorization
# Grant (RFC 8628) - no redirect URIs, the CLI polls the token endpoint while the user
# approves the request in the browser.
resource "keycloak_openid_client" "cli" {
  realm_id  = keycloak_realm.blcks.id
  client_id = "blcks-cli"
  name      = "blcks-cli"
  enabled   = true

  access_type = "PUBLIC"

  standard_flow_enabled        = false
  implicit_flow_enabled        = false
  direct_access_grants_enabled = false

  oauth2_device_authorization_grant_enabled = true
}

# Which scopes a client may ask for on top of its default ones. Keycloak offers every
# new client the same set, `offline_access` included; it is listed here so that the CLI
# keeps it, and left out of the console's list below so that only the CLI can open an
# offline session. The resource owns the whole list, thus a scope keycloak adds to its
# defaults later stays off both clients until it is named here.
resource "keycloak_openid_client_optional_scopes" "cli" {
  realm_id  = keycloak_realm.blcks.id
  client_id = keycloak_openid_client.cli.id

  optional_scopes = [
    "address",
    "phone",
    "offline_access",
    "microprofile-jwt",
  ]
}

resource "keycloak_openid_client_optional_scopes" "frontend" {
  realm_id  = keycloak_realm.blcks.id
  client_id = keycloak_openid_client.frontend.id

  optional_scopes = [
    "address",
    "phone",
    "microprofile-jwt",
  ]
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
