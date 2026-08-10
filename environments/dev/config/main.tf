# The blcks realm and clients on the environment's Keycloak. Separated from the
# base stack because it can only apply once ansible has deployed the stack onto
# the provisioned server: base infra -> ansible -> this config (orchestrated by
# `mise env:dev:provision`).

locals {
  dns_zone = "blcks-test.de"
}

# The base stack owns the keycloak bootstrap admin password.
data "terraform_remote_state" "base" {
  backend = "s3"

  config = {
    bucket = "blcks-dev-terraform-state"
    key    = "environments/dev/terraform.tfstate"
    region = "eu-central-1"
  }
}

provider "keycloak" {
  url       = "https://idp.${local.dns_zone}"
  client_id = "admin-cli"
  username  = "admin"
  password  = data.terraform_remote_state.base.outputs.keycloak_admin_password
}

module "blcks-keycloak" {
  source = "../../modules/blcks-keycloak"

  frontend_redirect_uris = ["https://console.${local.dns_zone}/*"]
  frontend_web_origins   = ["https://console.${local.dns_zone}"]

  # realm mail through the environment's scaleway transactional email domain,
  # provisioned by the base stack's blcks-mail module (smtps port, so implicit tls)
  smtp_host     = data.terraform_remote_state.base.outputs.smtp_host
  smtp_port     = tostring(data.terraform_remote_state.base.outputs.smtp_port)
  smtp_user     = data.terraform_remote_state.base.outputs.smtp_user
  smtp_password = data.terraform_remote_state.base.outputs.smtp_password
  smtp_ssl      = true
  smtp_from     = "no-reply@mail.${local.dns_zone}"
}
