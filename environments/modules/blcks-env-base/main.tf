module "mail" {
  source              = "../blcks-mail"
  root_domain         = var.dns_zone
  scaleway_project_id = var.scaleway_project_id
  environment         = var.name
}
