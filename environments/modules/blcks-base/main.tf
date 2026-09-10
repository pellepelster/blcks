# What an environment keeps across rebuilds of its servers: the transactional
# mail domain at Scaleway and its DNS records. The servers are in blcks-env.
module "mail" {
  source              = "../blcks-mail"
  root_domain         = var.dns_zone
  scaleway_project_id = var.scaleway_project_id
  environment         = var.name
}
