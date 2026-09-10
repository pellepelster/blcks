# What dev keeps across rebuilds: the mail domain, the backup bucket and the image
# repositories. The servers are in the instance stack, so they can be rebuilt while
# the mail domain stays verified and the backups and images stay in place.
module "blcks_dev_base" {
  source = "../../modules/blcks-base"

  name                = "dev"
  labels              = { "environment" = "dev" }
  dns_zone            = "blcks-test.de"
  scaleway_project_id = var.scaleway_project_id
}

# The mail module was called from this stack directly before blcks-base wrapped it.
moved {
  from = module.blcks_dev_mail
  to   = module.blcks_dev_base.module.mail
}
