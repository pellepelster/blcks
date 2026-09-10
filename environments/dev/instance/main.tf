# The dev servers, volumes, network, dns records and ECR repositories. Split from
# the base stack so the servers can be replaced or destroyed without touching the
# mail domain, whose DNS records take time to propagate.
module "blcks-dev" {
  source = "../../modules/blcks-env"

  name   = "dev"
  labels = { "environment" = "dev" }

  databases = ["blcks", "keycloak"]
  dns_zone  = "blcks-test.de"

  output_dir = abspath("${path.root}/../../../output/environments/dev")
}
