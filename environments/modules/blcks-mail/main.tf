locals {
  name = "blcks-${var.environment}"
}

resource "scaleway_tem_domain" "tem" {
  project_id = var.scaleway_project_id
  accept_tos = true
  name       = "mail.${var.root_domain}"
}

resource "scaleway_iam_application" "tem" {
  name = local.name
}

resource "scaleway_iam_policy" "tem" {
  name           = local.name
  application_id = scaleway_iam_application.tem.id

  rule {
    project_ids          = [var.scaleway_project_id]
    permission_set_names = ["TransactionalEmailEmailSmtpCreate"]
  }
}

resource "scaleway_iam_api_key" "tem" {
  description    = local.name
  application_id = scaleway_iam_application.tem.id
}

resource "hcloud_zone_rrset" "tem" {
  zone = var.root_domain
  name = "mail"
  type = "TXT"
  ttl  = 60
  records = [
    { value = "\"v=spf1 ${scaleway_tem_domain.tem.spf_config} -all\"" },
  ]
}

resource "hcloud_zone_rrset" "dkim" {
  zone = var.root_domain
  name = trimsuffix(scaleway_tem_domain.tem.dkim_name, ".${var.root_domain}.")
  type = "TXT"
  ttl  = 60
  records = [
    {
      value = provider::hcloud::txt_record(scaleway_tem_domain.tem.dkim_config)
    },
  ]
}

resource "hcloud_zone_rrset" "dmarc" {
  zone = var.root_domain
  name = "_dmarc.mail"
  type = "TXT"
  ttl  = 60
  records = [
    { value = "\"${scaleway_tem_domain.tem.dmarc_config}\"" },
  ]
}

resource "hcloud_zone_rrset" "mx" {
  zone = var.root_domain
  name = "mail"
  type = "MX"
  ttl  = 60
  records = [
    { value = scaleway_tem_domain.tem.mx_config },
  ]
}
