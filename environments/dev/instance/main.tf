# The dev servers, volumes, network and dns records. Split from the base stack so
# the servers can be replaced or destroyed without touching the mail domain, the
# backup bucket and the image repositories, which it reads from the base state.
data "terraform_remote_state" "base" {
  backend = "s3"

  config = {
    bucket = "blcks-dev-terraform-state"
    key    = "environments/dev/terraform.tfstate"
    region = "eu-central-1"
  }
}

module "blcks-dev" {
  source = "../../modules/blcks-env"

  name   = "dev"
  labels = { "environment" = "dev" }

  databases = ["blcks", "keycloak"]
  dns_zone  = "blcks-test.de"

  aws_region                = data.terraform_remote_state.base.outputs.aws_region
  backup_bucket             = data.terraform_remote_state.base.outputs.backup_bucket
  backup_access_key_id      = data.terraform_remote_state.base.outputs.backup_access_key_id
  backup_secret_access_key  = data.terraform_remote_state.base.outputs.backup_secret_access_key
  keycloak_repository_url   = data.terraform_remote_state.base.outputs.keycloak_repository_url
  controller_repository_url = data.terraform_remote_state.base.outputs.controller_repository_url
  server_access_key_id      = data.terraform_remote_state.base.outputs.server_access_key_id
  server_secret_access_key  = data.terraform_remote_state.base.outputs.server_secret_access_key

  output_dir = abspath("${path.root}/../../../output/environments/dev")
}
