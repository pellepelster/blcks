# The dev mail domain at Scaleway and its DNS records. The servers are in the
# instance stack, so they can be rebuilt while the mail domain stays verified.
module "blcks_dev_mail" {
  source              = "../../modules/blcks-mail"
  root_domain         = "blcks-test.de"
  scaleway_project_id = var.scaleway_project_id
  environment         = "dev"
}
