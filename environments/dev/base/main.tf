module "blcks-dev" {
  source = "../../modules/blcks-env"

  name   = "dev"
  labels = { "environment" = "dev" }

  databases = ["blcks", "keycloak"]
  dns_zone  = "blcks-test.de"

  # the hetzner integration test's servers ship their logs here from outside the
  # private network (see JavaSpringServiceHetznerIntegrationTest)
  victorialogs_public_ingest = true

  output_dir = abspath("${path.root}/../../../output/environments/dev")
}

module "blcks_dev_mail" {
  source              = "../../modules/blcks-mail"
  root_domain         = "blcks-test.de"
  scaleway_project_id = var.scaleway_project_id
  environment         = "dev"
}
