locals {
  dns_zone = "blcks.de"
}

data "terraform_remote_state" "base" {
  backend = "s3"

  config = {
    bucket = "blcks-prod-terraform-state"
    key    = "environments/prod/terraform.tfstate"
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

  smtp_host     = data.terraform_remote_state.base.outputs.smtp_host
  smtp_port     = tostring(data.terraform_remote_state.base.outputs.smtp_port)
  smtp_user     = data.terraform_remote_state.base.outputs.smtp_user
  smtp_password = data.terraform_remote_state.base.outputs.smtp_password
  smtp_ssl      = true
  smtp_from     = "no-reply@mail.${local.dns_zone}"
}
