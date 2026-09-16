module "blcks_env_base" {
  source              = "../../modules/blcks-env-base"
  name                = "prod"
  labels              = { "environment" = "prod" }
  dns_zone            = "blcks.de"
  databases           = ["blcks", "keycloak"]
  scaleway_project_id = var.scaleway_project_id
  prod                = true
}
