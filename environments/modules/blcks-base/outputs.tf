output "smtp_host" {
  description = "Host the environment sends mail through."
  value       = module.mail.smtp_host
}

output "smtp_port" {
  description = "SMTPS port of smtp_host; implicit TLS."
  value       = module.mail.smtp_port
}

output "smtp_user" {
  description = "Login for smtp_host."
  value       = module.mail.smtp_user
}

output "smtp_password" {
  description = "Password for smtp_user."
  value       = module.mail.smtp_password
  sensitive   = true
}
