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

output "aws_region" {
  description = "Region the backup bucket and the image repositories are in."
  value       = data.aws_region.current.name
}

output "backup_bucket" {
  description = "Bucket the database backups are written to."
  value       = aws_s3_bucket.backup.bucket
}

output "backup_access_key_id" {
  description = "Access key of the user that reads and writes the backup bucket; pgBackRest on the server uses it."
  value       = aws_iam_access_key.backup.id
}

output "backup_secret_access_key" {
  description = "Secret of backup_access_key_id."
  value       = aws_iam_access_key.backup.secret
  sensitive   = true
}

output "keycloak_repository_url" {
  description = "ECR repository the environment's Keycloak image is pushed to and pulled from."
  value       = aws_ecr_repository.keycloak.repository_url
}

output "controller_repository_url" {
  description = "ECR repository the environment's controller image is pushed to and pulled from."
  value       = aws_ecr_repository.controller.repository_url
}

output "server_access_key_id" {
  description = "Access key of the user the server pulls its images with."
  value       = aws_iam_access_key.server.id
}

output "server_secret_access_key" {
  description = "Secret of server_access_key_id."
  value       = aws_iam_access_key.server.secret
  sensitive   = true
}
