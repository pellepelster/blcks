module "blcks-dev" {
  source = "../modules/blcks-env"

  name   = "dev"
  labels = { "environment" = "dev" }

  output_dir = abspath("${path.root}/../../output/environments/dev")
}
