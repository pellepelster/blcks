module "blcks_prod_base" {
  source = "../../modules/blcks-env-base"

  name                = "prod"
  labels              = { "environment" = "prod" }
  dns_zone            = "blcks.de"
  databases           = ["blcks", "keycloak"]
  scaleway_project_id = var.scaleway_project_id
  prod                = true
}

module "blcks_prod" {
  source = "../../modules/blcks-env-instance"

  name   = "prod"
  labels = { "environment" = "prod" }

  # the base module states which databases there are, because it holds their passwords
  databases = module.blcks_prod_base.databases
  dns_zone  = "blcks.de"

  aws_region                = module.blcks_prod_base.aws_region
  backup_bucket             = module.blcks_prod_base.backup_bucket
  backup_access_key_id      = module.blcks_prod_base.backup_access_key_id
  backup_secret_access_key  = module.blcks_prod_base.backup_secret_access_key
  keycloak_repository_url   = module.blcks_prod_base.keycloak_repository_url
  controller_repository_url = module.blcks_prod_base.controller_repository_url
  server_access_key_id      = module.blcks_prod_base.server_access_key_id
  server_secret_access_key  = module.blcks_prod_base.server_secret_access_key

  # The secrets outlive the machines, so they are the base module's and only written
  # into the inventory here; see the moved blocks below for where they came from.
  postgres_superuser_password     = module.blcks_prod_base.postgres_superuser_password
  database_passwords              = module.blcks_prod_base.database_passwords
  controller_admin_token          = module.blcks_prod_base.controller_admin_token
  controller_secret_key           = module.blcks_prod_base.controller_secret_key
  keycloak_admin_password         = module.blcks_prod_base.keycloak_admin_password
  pgbackrest_cipher_pass          = module.blcks_prod_base.pgbackrest_cipher_pass
  restic_password                 = module.blcks_prod_base.restic_password
  victorialogs_search_password    = module.blcks_prod_base.victorialogs_search_password
  victorialogs_ingest_password    = module.blcks_prod_base.victorialogs_ingest_password
  victorialogs_signing_key        = module.blcks_prod_base.victorialogs_signing_key
  victorialogs_signing_public_key = module.blcks_prod_base.victorialogs_signing_public_key

  output_dir = abspath("${path.root}/../../../output/environments/prod")
}

# The mail domain and the AWS resources were in blcks-env and a direct blcks-mail
# call before blcks-base took them over.
moved {
  from = module.blcks_prod_mail
  to   = module.blcks_prod_base.module.mail
}

moved {
  from = module.blcks_prod.aws_s3_bucket.backup
  to   = module.blcks_prod_base.aws_s3_bucket.backup
}

moved {
  from = module.blcks_prod.aws_s3_bucket_public_access_block.backup
  to   = module.blcks_prod_base.aws_s3_bucket_public_access_block.backup
}

moved {
  from = module.blcks_prod.aws_iam_user.backup
  to   = module.blcks_prod_base.aws_iam_user.backup
}

moved {
  from = module.blcks_prod.aws_iam_user_policy.backup
  to   = module.blcks_prod_base.aws_iam_user_policy.backup
}

moved {
  from = module.blcks_prod.aws_iam_access_key.backup
  to   = module.blcks_prod_base.aws_iam_access_key.backup
}

moved {
  from = module.blcks_prod.aws_ecr_repository.keycloak
  to   = module.blcks_prod_base.aws_ecr_repository.keycloak
}

moved {
  from = module.blcks_prod.aws_ecr_repository.controller
  to   = module.blcks_prod_base.aws_ecr_repository.controller
}

moved {
  from = module.blcks_prod.aws_ecr_lifecycle_policy.images
  to   = module.blcks_prod_base.aws_ecr_lifecycle_policy.images
}

moved {
  from = module.blcks_prod.aws_iam_user.server
  to   = module.blcks_prod_base.aws_iam_user.server
}

moved {
  from = module.blcks_prod.aws_iam_user_policy.server
  to   = module.blcks_prod_base.aws_iam_user_policy.server
}

moved {
  from = module.blcks_prod.aws_iam_access_key.server
  to   = module.blcks_prod_base.aws_iam_access_key.server
}

# The generated secrets were beside the servers in blcks-env-instance before blcks-base
# took them over: they outlive a rebuilt machine, and two of them are hashed into the
# paths of the backup repositories, so regenerating them would leave every backup
# behind. dev moved its two state files by hand; here both modules share one state.

moved {
  from = module.blcks_prod.random_password.postgres_superuser
  to   = module.blcks_prod_base.random_password.postgres_superuser
}

moved {
  from = module.blcks_prod.random_password.database
  to   = module.blcks_prod_base.random_password.database
}

moved {
  from = module.blcks_prod.random_password.controller_admin_token
  to   = module.blcks_prod_base.random_password.controller_admin_token
}

moved {
  from = module.blcks_prod.random_password.keycloak_admin
  to   = module.blcks_prod_base.random_password.keycloak_admin
}

moved {
  from = module.blcks_prod.random_password.pgbackrest_cipher
  to   = module.blcks_prod_base.random_password.pgbackrest_cipher
}

moved {
  from = module.blcks_prod.random_password.restic
  to   = module.blcks_prod_base.random_password.restic
}

moved {
  from = module.blcks_prod.random_password.victorialogs_search
  to   = module.blcks_prod_base.random_password.victorialogs_search
}

moved {
  from = module.blcks_prod.random_password.victorialogs_ingest
  to   = module.blcks_prod_base.random_password.victorialogs_ingest
}

moved {
  from = module.blcks_prod.tls_private_key.victorialogs_signing
  to   = module.blcks_prod_base.tls_private_key.victorialogs_signing
}
