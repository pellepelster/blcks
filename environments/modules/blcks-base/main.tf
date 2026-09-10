# What an environment keeps across rebuilds of its servers: the transactional
# mail domain at Scaleway with its DNS records, the backup bucket, the image
# registry and the AWS identities the server uses for both (aws.tf). The servers
# are in blcks-env, which takes these as inputs.
module "mail" {
  source              = "../blcks-mail"
  root_domain         = var.dns_zone
  scaleway_project_id = var.scaleway_project_id
  environment         = var.name
}
