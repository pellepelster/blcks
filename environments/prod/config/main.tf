# The blcks realm and clients on the environment's Keycloak. Separated from the
# base stack because it can only apply once ansible has deployed the stack onto
# the provisioned server: base infra -> ansible -> this config (orchestrated by
# `mise env:prod:provision`).

locals {
  dns_zone = "blcks.de"
}

# The base stack owns the mail domain the realm sends through, and the keycloak
# bootstrap admin password: it outlives a rebuilt controller, like every other secret
# of the environment.
data "terraform_remote_state" "base" {
  backend = "s3"

  config = {
    bucket = "blcks-prod-terraform-state"
    key    = "environments/prod/terraform.tfstate"
    region = "eu-central-1"
  }
}

# Keycloak's admin surface is not served on the public host: caddy refuses
# `/admin/*` and `/realms/master*` there. This stack reaches it through an ssh
# tunnel to the controller, which `mise env:prod:tf:config:*` opens around the
# terraform run; `mise env:prod:keycloak:tunnel` opens the same one by hand.
#
# The tunnel is why the url is plain http on the loopback. Keycloak still issues
# its tokens under the public hostname, and accepts them on this address because
# the admin api is a backchannel caller.
variable "keycloak_url" {
  description = "How this stack reaches keycloak's admin api; the ssh tunnel to the controller by default."
  type        = string
  default     = "http://localhost:18081"
}

provider "keycloak" {
  url       = var.keycloak_url
  client_id = "admin-cli"
  username  = "admin"
  password  = data.terraform_remote_state.base.outputs.keycloak_admin_password
}

module "blcks-keycloak" {
  source = "../../modules/blcks-keycloak"

  frontend_redirect_uris = ["https://console.${local.dns_zone}/*"]
  frontend_web_origins   = ["https://console.${local.dns_zone}"]
  console_url            = "https://console.${local.dns_zone}"

  # realm mail through the environment's scaleway transactional email domain,
  # provisioned by the base stack's blcks-mail module (smtps port, so implicit tls)
  smtp_host     = data.terraform_remote_state.base.outputs.smtp_host
  smtp_port     = tostring(data.terraform_remote_state.base.outputs.smtp_port)
  smtp_user     = data.terraform_remote_state.base.outputs.smtp_user
  smtp_password = data.terraform_remote_state.base.outputs.smtp_password
  smtp_ssl      = true
  smtp_from     = "no-reply@mail.${local.dns_zone}"
}
