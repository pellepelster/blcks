# The backup bucket, the image registry and the identities the server uses for
# both; blcks-env writes them into the ansible inventory.

data "aws_region" "current" {}

resource "aws_s3_bucket" "backup" {
  bucket = "blcks-${var.name}-backup"
  tags   = var.labels
}

resource "aws_s3_bucket_public_access_block" "backup" {
  bucket                  = aws_s3_bucket.backup.id
  block_public_acls       = true
  block_public_policy     = true
  ignore_public_acls      = true
  restrict_public_buckets = true
}

resource "aws_iam_user" "backup" {
  name = "blcks-${var.name}-backup"
  tags = var.labels
}

resource "aws_iam_user_policy" "backup" {
  name = "blcks-${var.name}-backup"
  user = aws_iam_user.backup.name

  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Sid      = "ListTheBackupBucket"
        Effect   = "Allow"
        Action   = ["s3:ListBucket", "s3:GetBucketLocation", "s3:ListBucketMultipartUploads"]
        Resource = aws_s3_bucket.backup.arn
      },
      {
        Sid    = "ReadWriteBackupObjects"
        Effect = "Allow"
        Action = [
          "s3:GetObject",
          "s3:PutObject",
          "s3:DeleteObject",
          "s3:AbortMultipartUpload",
          "s3:ListMultipartUploadParts",
        ]
        Resource = "${aws_s3_bucket.backup.arn}/*"
      },
    ]
  })
}

resource "aws_iam_access_key" "backup" {
  user = aws_iam_user.backup.name
}

# Registry for the images the environment runs, e.g. the Keycloak image with the
# blcks login theme baked in.
resource "aws_ecr_repository" "keycloak" {
  name = "blcks-${var.name}/keycloak"
  tags = var.labels

  # the environment is disposable, so `terraform destroy` may drop the images
  force_delete = true

  image_scanning_configuration {
    scan_on_push = true
  }
}

resource "aws_ecr_repository" "controller" {
  name = "blcks-${var.name}/controller"
  tags = var.labels

  force_delete = true

  image_scanning_configuration {
    scan_on_push = true
  }
}

# Untagged images are the leftovers of pushing a new :latest; nothing can pull
# them, so keep only a short grace period for an accidental overwrite.
resource "aws_ecr_lifecycle_policy" "images" {
  for_each = {
    keycloak   = aws_ecr_repository.keycloak.name
    controller = aws_ecr_repository.controller.name
  }

  repository = each.value

  policy = jsonencode({
    rules = [
      {
        rulePriority = 1
        description  = "expire untagged images after 7 days"
        selection = {
          tagStatus   = "untagged"
          countType   = "sinceImagePushed"
          countUnit   = "days"
          countNumber = 7
        }
        action = { type = "expire" }
      },
    ]
  })
}

# What the environment's server is allowed to do in AWS: pull its images and
# read/write its own backups. The permissions sit directly on the user because
# Hetzner has no instance profiles - a long lived key lives on the host either
# way, so an assumable role would add an STS dependency without shrinking the
# blast radius, and pgBackRest cannot assume a role at all.
resource "aws_iam_user" "server" {
  name = "blcks-${var.name}-server"
  tags = var.labels
}

resource "aws_iam_user_policy" "server" {
  name = "blcks-${var.name}-server"
  user = aws_iam_user.server.name

  policy = jsonencode({
    Version = "2012-10-17"
    Statement = [
      {
        Sid    = "AuthenticateAgainstEcr"
        Effect = "Allow"
        # the token endpoint is account wide and cannot be scoped to a repository
        Action   = ["ecr:GetAuthorizationToken"]
        Resource = "*"
      },
      {
        Sid    = "PullImages"
        Effect = "Allow"
        Action = [
          "ecr:BatchGetImage",
          "ecr:GetDownloadUrlForLayer",
          "ecr:BatchCheckLayerAvailability",
          "ecr:DescribeImages",
          "ecr:ListImages",
        ]
        Resource = [aws_ecr_repository.keycloak.arn, aws_ecr_repository.controller.arn]
      },
      {
        Sid      = "ListTheBackupBucket"
        Effect   = "Allow"
        Action   = ["s3:ListBucket", "s3:GetBucketLocation", "s3:ListBucketMultipartUploads"]
        Resource = aws_s3_bucket.backup.arn
      },
      {
        Sid    = "ReadWriteBackupObjects"
        Effect = "Allow"
        Action = [
          "s3:GetObject",
          "s3:PutObject",
          "s3:DeleteObject",
          "s3:AbortMultipartUpload",
          "s3:ListMultipartUploadParts",
        ]
        Resource = "${aws_s3_bucket.backup.arn}/*"
      },
    ]
  })
}

resource "aws_iam_access_key" "server" {
  user = aws_iam_user.server.name
}
