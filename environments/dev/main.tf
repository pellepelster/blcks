module "blcks-dev" {
  source = "../modules/blcks-env"

  name   = "dev"
  labels = { "environment" = "dev" }

  databases = ["blcks", "keycloak"]

  output_dir = abspath("${path.root}/../../output/environments/dev")
}
