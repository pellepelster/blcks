module "blcks_prod_base" {
  source = "../../modules/blcks-env-base"

  name                = "prod"
  labels              = { "environment" = "prod" }
  dns_zone            = "blcks.de"
  scaleway_project_id = var.scaleway_project_id
}

module "blcks_prod" {
  source = "../../modules/blcks-env-instance"

  name   = "prod"
  labels = { "environment" = "prod" }

  databases = ["blcks", "keycloak"]
  dns_zone  = "blcks.de"

  aws_region                = module.blcks_prod_base.aws_region
  backup_bucket             = module.blcks_prod_base.backup_bucket
  backup_access_key_id      = module.blcks_prod_base.backup_access_key_id
  backup_secret_access_key  = module.blcks_prod_base.backup_secret_access_key
  keycloak_repository_url   = module.blcks_prod_base.keycloak_repository_url
  controller_repository_url = module.blcks_prod_base.controller_repository_url
  server_access_key_id      = module.blcks_prod_base.server_access_key_id
  server_secret_access_key  = module.blcks_prod_base.server_secret_access_key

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
