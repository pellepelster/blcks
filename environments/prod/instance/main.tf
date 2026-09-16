data "terraform_remote_state" "base" {
  backend = "s3"

  config = {
    bucket = "blcks-prod-terraform-state"
    key    = "environments/prod/terraform.tfstate"
    region = "eu-central-1"
  }
}

module "blcks_env_instance" {
  source = "../../modules/blcks-env-instance"

  name   = "prod"
  labels = { "environment" = "prod" }

  # the base stack states which databases there are, because it holds their passwords
  databases = data.terraform_remote_state.base.outputs.databases
  dns_zone  = "blcks.de"

  aws_region                = data.terraform_remote_state.base.outputs.aws_region
  backup_bucket             = data.terraform_remote_state.base.outputs.backup_bucket
  backup_access_key_id      = data.terraform_remote_state.base.outputs.backup_access_key_id
  backup_secret_access_key  = data.terraform_remote_state.base.outputs.backup_secret_access_key
  keycloak_repository_url   = data.terraform_remote_state.base.outputs.keycloak_repository_url
  controller_repository_url = data.terraform_remote_state.base.outputs.controller_repository_url
  server_access_key_id      = data.terraform_remote_state.base.outputs.server_access_key_id
  server_secret_access_key  = data.terraform_remote_state.base.outputs.server_secret_access_key

  # The secrets outlive this stack, so they are the base stack's and only written into
  # the inventory here; destroying and applying this stack keeps every one of them.
  postgres_superuser_password     = data.terraform_remote_state.base.outputs.postgres_superuser_password
  database_passwords              = data.terraform_remote_state.base.outputs.database_passwords
  controller_admin_token          = data.terraform_remote_state.base.outputs.controller_admin_token
  controller_secret_key           = data.terraform_remote_state.base.outputs.controller_secret_key
  keycloak_admin_password         = data.terraform_remote_state.base.outputs.keycloak_admin_password
  pgbackrest_cipher_pass          = data.terraform_remote_state.base.outputs.pgbackrest_cipher_pass
  restic_password                 = data.terraform_remote_state.base.outputs.restic_password
  victorialogs_search_password    = data.terraform_remote_state.base.outputs.victorialogs_search_password
  victorialogs_ingest_password    = data.terraform_remote_state.base.outputs.victorialogs_ingest_password
  victorialogs_signing_key        = data.terraform_remote_state.base.outputs.victorialogs_signing_key
  victorialogs_signing_public_key = data.terraform_remote_state.base.outputs.victorialogs_signing_public_key

  output_dir = abspath("${path.root}/../../../output/environments/prod")
}
