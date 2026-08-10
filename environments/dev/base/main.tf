module "blcks-dev" {
  source = "../modules/blcks-env"

  name   = "dev"
  labels = { "environment" = "dev" }

  databases = ["blcks", "keycloak"]

  dns_zone = "blcks-test.de"

  output_dir = abspath("${path.root}/../../output/environments/dev")
}
