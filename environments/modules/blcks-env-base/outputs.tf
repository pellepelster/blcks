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

# The secrets of the environment; see secrets.tf for why they live here. Every consumer
# reads them from this stack: blcks-env-instance writes them into the ansible inventory,
# and the config stack authenticates keycloak with one of them.

output "databases" {
  description = "The databases this environment holds, which is where the names and the passwords below agree."
  value       = var.databases
}

output "postgres_superuser_password" {
  description = "Password of the postgres superuser of the environment's cluster."
  value       = random_password.postgres_superuser.result
  sensitive   = true
}

output "database_passwords" {
  description = "Password per application database's owner role, by database name."
  value       = { for name, password in random_password.database : name => password.result }
  sensitive   = true
}

output "controller_admin_token" {
  description = "Admin token of the controller api; what the admin CLI authenticates with."
  value       = random_password.controller_admin_token.result
  sensitive   = true
}

output "controller_secret_key" {
  description = "Key the controller encrypts its secrets table with; key version 2 in solidblocks.secret-keys."
  value       = random_password.controller_secret_key.result
  sensitive   = true
}

output "keycloak_admin_password" {
  description = "Password of keycloak's bootstrap admin; consumed by the config stack's keycloak provider."
  value       = random_password.keycloak_admin.result
  sensitive   = true
}

output "pgbackrest_cipher_pass" {
  description = "Passphrase the pgBackRest repository is encrypted with, and part of its path."
  value       = random_password.pgbackrest_cipher.result
  sensitive   = true
}

output "restic_password" {
  description = "Password the restic repositories are encrypted with, and part of their paths."
  value       = random_password.restic.result
  sensitive   = true
}

output "victorialogs_search_password" {
  description = "Password of the log store account the controller queries with."
  value       = random_password.victorialogs_search.result
  sensitive   = true
}

output "victorialogs_ingest_password" {
  description = "Password of the log store account the shippers write with."
  value       = random_password.victorialogs_ingest.result
  sensitive   = true
}

output "victorialogs_signing_key" {
  description = "Private key the controller signs the machines' log write tokens with."
  value       = tls_private_key.victorialogs_signing.private_key_pem_pkcs8
  sensitive   = true
}

output "victorialogs_signing_public_key" {
  description = "Public half of victorialogs_signing_key, which the log store verifies the tokens against."
  value       = tls_private_key.victorialogs_signing.public_key_pem
}
