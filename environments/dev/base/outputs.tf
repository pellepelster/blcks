output "smtp_host" {
  value = module.blcks_dev_mail.smtp_host
}

output "smtp_port" {
  value = module.blcks_dev_mail.smtp_port
}

output "smtp_user" {
  value = module.blcks_dev_mail.smtp_user
}

output "smtp_password" {
  value     = module.blcks_dev_mail.smtp_password
  sensitive = true
}
