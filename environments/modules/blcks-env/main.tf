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

resource "random_password" "postgres_superuser" {
  length  = 32
  special = false
}

# One password per application database's owner role; kept in state (like the
# superuser password) so it survives server replacement and stays the single
# source every consumer (ansible, app configs, terraform output) reads from.
resource "random_password" "database" {
  for_each = var.databases

  length  = 32
  special = false
}

# Passphrase for the pgBackRest repository encryption. It belongs to the
# repository, not the server: it is kept in state so a replaced server can still
# restore, and changing it makes the existing backups unreadable.
resource "random_password" "pgbackrest_cipher" {
  length  = 32
  special = false
}

locals {
  ssh_dir           = "${var.output_dir}/ssh"
  ansible_dir       = "${var.output_dir}/ansible"
  private_key_file  = abspath("${local.ssh_dir}/id_ed25519")
  known_hosts_file  = abspath("${local.ssh_dir}/known_hosts")
  ssh_config_file   = abspath("${local.ssh_dir}/config")
  inventory_file    = "${local.ansible_dir}/inventory.yml"
  postgres_data_dir = "${var.storage_mount_point}/postgres"
}

resource "tls_private_key" "ssh" {
  algorithm = "ED25519"
}

resource "hcloud_ssh_key" "blcks" {
  name       = "blcks-${var.name}"
  public_key = tls_private_key.ssh.public_key_openssh
  labels     = var.labels
}

resource "hcloud_server" "blcks" {
  name        = "blcks-${var.name}"
  server_type = var.server_type
  location    = var.location
  image       = var.image
  ssh_keys    = concat([hcloud_ssh_key.blcks.name], var.ssh_keys)

  labels = merge(var.labels, {
    "blcks-environment" = var.name
  })

  public_net {
    ipv4_enabled = true
    ipv6_enabled = true
  }
}

resource "hcloud_volume" "data" {
  name     = "blcks-${var.name}-data"
  size     = var.volume_size
  location = var.location
  format   = "ext4"

  labels = merge(var.labels, {
    "blcks-environment" = var.name
  })
}

resource "hcloud_volume_attachment" "data" {
  volume_id = hcloud_volume.data.id
  server_id = hcloud_server.blcks.id
  automount = false
}

resource "local_sensitive_file" "private_key" {
  content              = tls_private_key.ssh.private_key_openssh
  filename             = local.private_key_file
  file_permission      = "0600"
  directory_permission = "0700"
}

resource "local_file" "public_key" {
  content              = tls_private_key.ssh.public_key_openssh
  filename             = "${local.ssh_dir}/id_ed25519.pub"
  file_permission      = "0644"
  directory_permission = "0700"
}

# `ssh -F <output>/ssh/config <name>` connects without touching the user's ssh setup.
resource "local_file" "ssh_config" {
  filename             = local.ssh_config_file
  file_permission      = "0644"
  directory_permission = "0700"
  content              = <<-EOT
    # matches the alias (`ssh -F ... ${var.name}`) and the address ansible dials
    Host ${var.name} ${hcloud_server.blcks.ipv4_address}
      HostName ${hcloud_server.blcks.ipv4_address}
      User root
      IdentityFile ${local.private_key_file}
      IdentitiesOnly yes
      # the environment is disposable, so its host keys are kept out of ~/.ssh
      UserKnownHostsFile ${local.known_hosts_file}
      StrictHostKeyChecking accept-new
  EOT
}

# holds the backup and database credentials, hence sensitive
resource "local_sensitive_file" "ansible_inventory" {
  filename             = local.inventory_file
  file_permission      = "0600"
  directory_permission = "0700"
  content = yamlencode({
    blcks = {
      hosts = {
        (var.name) = {
          ansible_host = hcloud_server.blcks.ipv4_address
        }
      }
      vars = {
        ansible_user                 = "root"
        ansible_ssh_private_key_file = local.private_key_file
        ansible_ssh_common_args      = "-F ${local.ssh_config_file}"

        storage_device      = hcloud_volume.data.linux_device
        storage_mount_point = var.storage_mount_point

        postgres_standalone_instance_id        = "blcks-${var.name}"
        postgres_standalone_base_data_dir      = local.postgres_data_dir
        postgres_standalone_superuser_password = random_password.postgres_superuser.result

        postgres_standalone_pgbackrest_enabled       = true
        postgres_standalone_pgbackrest_s3_bucket     = aws_s3_bucket.backup.bucket
        postgres_standalone_pgbackrest_s3_region     = data.aws_region.current.name
        postgres_standalone_pgbackrest_s3_endpoint   = "s3.${data.aws_region.current.name}.amazonaws.com"
        postgres_standalone_pgbackrest_s3_key        = aws_iam_access_key.backup.id
        postgres_standalone_pgbackrest_s3_key_secret = aws_iam_access_key.backup.secret
        postgres_standalone_pgbackrest_cipher_pass   = random_password.pgbackrest_cipher.result

        blcks_postgres_databases = [
          for name in sort(var.databases) : { name = name, owner = name }
        ]
        blcks_postgres_databases_passwords = {
          for name, password in random_password.database : name => password.result
        }
      }
    }
  })
}
