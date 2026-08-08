# The blcks realm and clients on the environment's Keycloak. Provisioned with
# the rest of the environment, but only reachable once ansible has deployed the
# stack: the very first `tf:apply` of an environment fails on these resources
# until `env:dev:ansible:run` has run, and succeeds on the next apply.
provider "keycloak" {
  url       = "https://idp.${var.dns_zone}"
  client_id = "admin-cli"
  username  = "admin"
  password  = random_password.keycloak_admin.result
}

module "keycloak" {
  count = var.dns_zone == "" ? 0 : 1

  source = "../blcks-keycloak"

  frontend_redirect_uris = ["https://console.${var.dns_zone}/*"]
  frontend_web_origins   = ["https://console.${var.dns_zone}"]

  # the environment has no mail sink
  smtp_host = ""
}
