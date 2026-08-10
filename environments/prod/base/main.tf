module "blcks_prod" {
  source = "../../modules/blcks-env"

  name   = "prod"
  labels = { "environment" = "prod" }

  databases = ["blcks", "keycloak"]
  dns_zone  = "blcks.de"

  output_dir = abspath("${path.root}/../../../output/environments/prod")
}

module "blcks_prod_mail" {
  source              = "../../modules/blcks-mail"
  root_domain         = "blcks.de"
  scaleway_project_id = var.scaleway_project_id
  environment         = "prod"
}
