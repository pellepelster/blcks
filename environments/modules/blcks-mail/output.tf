output "smtp_host" {
  value = scaleway_tem_domain.tem.smtp_host
}

output "smtp_port" {
  value = scaleway_tem_domain.tem.smtps_port
}

output "smtp_user" {
  value = scaleway_tem_domain.tem.smtps_auth_user
}

output "smtp_password" {
  value     = scaleway_iam_api_key.tem.secret_key
  sensitive = true
}
