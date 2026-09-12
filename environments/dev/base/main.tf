module "blcks_env_base" {
  source              = "../../modules/blcks-env-base"
  name                = "dev"
  labels              = { "environment" = "dev" }
  dns_zone            = "blcks-test.de"
  databases           = ["blcks", "keycloak"]
  scaleway_project_id = var.scaleway_project_id
  prod                = false
}
