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

resource "random_password" "controller_admin_token" {
  length  = 48
  special = false
}

resource "random_password" "keycloak_admin" {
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
  postgres_data_dir = "${var.storage_volume_dir}/postgres"

  victorialogs_data_dir = "${var.storage_volume_dir}/victorialogs"
  logs_server_type      = var.logs_server_type != "" ? var.logs_server_type : var.server_type
}

resource "tls_private_key" "ssh" {
  algorithm = "ED25519"
}

# Pre-generated host keys pin the server's ssh identity in state: a replaced
# server (taint/rebuild) comes back with the same identity, so the pinned
# known_hosts below stays valid and clients never see a host key change.
resource "tls_private_key" "host_ed25519" {
  algorithm = "ED25519"
}

resource "tls_private_key" "host_rsa" {
  algorithm = "RSA"
  rsa_bits  = 4096
}

resource "hcloud_ssh_key" "blcks" {
  name       = "blcks-${var.name}-controller"
  public_key = tls_private_key.ssh.public_key_openssh
  labels     = var.labels
}

# The server's addresses live outside its lifecycle: with auto_delete off a
# replaced server releases the primary IPs instead of deleting them, so the
# next server comes up under the same addresses and DNS stays untouched.
resource "hcloud_primary_ip" "ipv4" {
  name        = "blcks-${var.name}-controller-ipv4"
  location    = var.location
  type        = "ipv4"
  auto_delete = false
  labels      = var.labels
}

resource "hcloud_primary_ip" "ipv6" {
  name        = "blcks-${var.name}-controller-ipv6"
  location    = var.location
  type        = "ipv6"
  auto_delete = false
  labels      = var.labels
}

# Only ssh and the web ports are reachable from the internet; everything else the
# server runs (postgres, the container ports, caddy's config api) stays local.
# Outbound is unrestricted, which hcloud does by default when no out rules exist.
resource "hcloud_firewall" "server" {
  name   = "blcks-${var.name}-controller"
  labels = var.labels

  dynamic "rule" {
    for_each = toset(["22", "80", "443"])

    content {
      direction  = "in"
      protocol   = "tcp"
      port       = rule.value
      source_ips = ["0.0.0.0/0", "::/0"]
    }
  }

  # http/3, which caddy publishes alongside tcp 443
  rule {
    direction  = "in"
    protocol   = "udp"
    port       = "443"
    source_ips = ["0.0.0.0/0", "::/0"]
  }

  rule {
    direction  = "in"
    protocol   = "icmp"
    source_ips = ["0.0.0.0/0", "::/0"]
  }
}

resource "hcloud_server" "blcks" {
  name         = "blcks-${var.name}-controller"
  server_type  = var.server_type
  location     = var.location
  image        = var.image
  ssh_keys     = concat([hcloud_ssh_key.blcks.name], var.ssh_keys)
  firewall_ids = [hcloud_firewall.server.id]

  # cloud-init installs the pinned host keys before sshd first starts, and only
  # those: the image's pre-baked keys are deleted and nothing else is generated.
  # (a changed user_data replaces the server)
  user_data = join("\n", ["#cloud-config", yamlencode({
    ssh_deletekeys  = true
    ssh_genkeytypes = []
    ssh_keys = {
      ed25519_private = tls_private_key.host_ed25519.private_key_openssh
      ed25519_public  = tls_private_key.host_ed25519.public_key_openssh
      rsa_private     = tls_private_key.host_rsa.private_key_openssh
      rsa_public      = tls_private_key.host_rsa.public_key_openssh
    }
  })])

  labels = merge(var.labels, {
    "blcks-environment" = var.name
  })

  public_net {
    ipv4_enabled = true
    ipv4         = hcloud_primary_ip.ipv4.id
    ipv6_enabled = true
    ipv6         = hcloud_primary_ip.ipv6.id
  }

  # see hcloud_server.logs: attached inline so the attachment is part of the
  # server rather than a resource that races its boot. An already running server
  # only picks the private address up on its next reboot.
  network {
    network_id = hcloud_network.this.id
    ip         = local.controller_private_ipv4
  }

  depends_on = [hcloud_network_subnet.this]
}

resource "hcloud_volume" "data" {
  name     = "blcks-${var.name}-controller-data"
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

# Every name and address a server of this environment is reached under, together
# with the host keys pinned for it. Keyed by server name, which is also the name
# the generated ssh config answers to.
locals {
  ssh_hosts = {
    (hcloud_server.blcks.name) = {
      address = hcloud_primary_ip.ipv4.ip_address
      names = compact([
        hcloud_primary_ip.ipv4.ip_address,
        cidrhost(hcloud_primary_ip.ipv6.ip_network, 1),
        local.controller_private_ipv4,
        var.dns_zone,
      ])
      keys = [
        tls_private_key.host_ed25519.public_key_openssh,
        tls_private_key.host_rsa.public_key_openssh,
      ]
    }

    (hcloud_server.logs.name) = {
      address = hcloud_primary_ip.logs_ipv4.ip_address
      names = compact([
        hcloud_primary_ip.logs_ipv4.ip_address,
        cidrhost(hcloud_primary_ip.logs_ipv6.ip_network, 1),
        local.logs_private_ipv4,
        var.dns_zone == "" ? "" : "logs.internal.${var.dns_zone}",
      ])
      keys = [
        tls_private_key.logs_host_ed25519.public_key_openssh,
        tls_private_key.logs_host_rsa.public_key_openssh,
      ]
    }
  }
}

# Each server's identity for every address it is reached under, written from the
# pre-generated host keys: ssh verifies against this instead of learning keys on
# first use.
resource "local_file" "known_hosts" {
  filename             = local.known_hosts_file
  file_permission      = "0644"
  directory_permission = "0700"
  content = join("\n", flatten([
    for name, host in local.ssh_hosts : [
      for key in host.keys : "${join(",", host.names)} ${chomp(key)}"
    ]
  ]))
}

# `ssh -F <output>/ssh/config <name>` connects without touching the user's ssh setup.
resource "local_file" "ssh_config" {
  filename             = local.ssh_config_file
  file_permission      = "0644"
  directory_permission = "0700"
  content = join("\n", [
    for name, host in local.ssh_hosts : <<-EOT
      # matches the server name (`ssh -F ... ${name}`) and the address ansible dials
      Host ${name} ${host.address}
        HostName ${host.address}
        User root
        IdentityFile ${local.private_key_file}
        IdentitiesOnly yes
        # the host keys are pinned (pre-generated and installed via cloud-init),
        # so the identity is asserted up front instead of learned on first use
        UserKnownHostsFile ${local.known_hosts_file}
        StrictHostKeyChecking yes
    EOT
  ])
}

# holds the backup and database credentials, hence sensitive
resource "local_sensitive_file" "ansible_inventory" {
  filename             = local.inventory_file
  file_permission      = "0600"
  directory_permission = "0700"
  content = yamlencode({
    # shared by every host of the environment; the group vars below win over these
    all = {
      vars = {
        ansible_user                 = "root"
        ansible_ssh_private_key_file = local.private_key_file
        ansible_ssh_common_args      = "-F ${local.ssh_config_file}"

        storage_volume_dir = var.storage_volume_dir
      }
    }

    blcks-controller = {
      hosts = {
        (var.name) = {
          ansible_host          = hcloud_primary_ip.ipv4.ip_address
          blcks_controller_ipv6 = cidrhost(hcloud_primary_ip.ipv6.ip_network, 1)
          blcks_controller_ipv4 = hcloud_primary_ip.ipv4.ip_address
        }
      }
      vars = {
        storage_volume_device = hcloud_volume.data.linux_device

        # no dash: systemd unescapes it to "/" in the postgresql@ unit instance name
        postgres_standalone_instance_id        = "blcks_${var.name}"
        postgres_standalone_base_data_dir      = local.postgres_data_dir
        postgres_standalone_superuser_password = random_password.postgres_superuser.result

        postgres_standalone_pgbackrest_enabled       = true
        postgres_standalone_pgbackrest_s3_bucket     = aws_s3_bucket.backup.bucket
        postgres_standalone_pgbackrest_s3_region     = data.aws_region.current.name
        postgres_standalone_pgbackrest_s3_endpoint   = "s3.${data.aws_region.current.name}.amazonaws.com"
        postgres_standalone_pgbackrest_s3_key        = aws_iam_access_key.backup.id
        postgres_standalone_pgbackrest_s3_key_secret = aws_iam_access_key.backup.secret
        postgres_standalone_pgbackrest_cipher_pass   = random_password.pgbackrest_cipher.result

        docker_quadlet_ecr_registries = [
          { registry = split("/", aws_ecr_repository.keycloak.repository_url)[0], region = data.aws_region.current.name },
        ]
        docker_quadlet_ecr_access_key = aws_iam_access_key.server.id
        docker_quadlet_ecr_secret_key = aws_iam_access_key.server.secret

        blcks_keycloak_image   = "${aws_ecr_repository.keycloak.repository_url}:latest"
        blcks_controller_image = "${aws_ecr_repository.controller.repository_url}:latest"

        blcks_controller_admin_token  = random_password.controller_admin_token.result
        blcks_root_domain             = var.dns_zone
        blcks_keycloak_admin_password = random_password.keycloak_admin.result

        blcks_postgres_databases = [
          for name in sort(var.databases) : { name = name, owner = name }
        ]
        blcks_postgres_databases_passwords = {
          for name, password in random_password.database : name => password.result
        }

        # how the controller and every shipper reach the log store: tls on its
        # public name, so the machines outside the private network reach it the
        # same way. The shippers write with the ingest password, the page
        # metrics endpoint queries with the search one.
        blcks_victorialogs_url             = local.victorialogs_url
        blcks_victorialogs_search_password = random_password.victorialogs_search.result
        blcks_victorialogs_ingest_password = random_password.victorialogs_ingest.result
        # the pem's body alone, on one line: it travels into a quadlet unit file,
        # whose format is one key=value per line (see docker_quadlet)
        blcks_victorialogs_signing_key = replace(replace(replace(
          tls_private_key.victorialogs_signing.private_key_pem_pkcs8,
        "-----BEGIN PRIVATE KEY-----", ""), "-----END PRIVATE KEY-----", ""), "\n", "")
      }
    }

    blcks-logs = {
      hosts = {
        # a name of its own: ansible inventory host names are global, so a second
        # host named like the controller would merge into it instead of being a
        # separate host
        "${var.name}-logs" = {
          ansible_host = hcloud_primary_ip.logs_ipv4.ip_address
        }
      }
      vars = {
        storage_volume_device = hcloud_volume.logs_data.linux_device

        victorialogs_base_data_dir = local.victorialogs_data_dir
        # on every address: what faces the network is caddy's tls listener,
        # with vmauth behind it (see logs.tf for the firewall)
        victorialogs_listen_address = "0.0.0.0"
        victorialogs_tls_hostname   = local.logs_hostname
        # without a zone there is no public name to issue a certificate for
        victorialogs_tls_internal = var.dns_zone == ""
        victorialogs_users = [
          {
            username = "controller"
            password = random_password.victorialogs_search.result
            paths    = ["/select/.*"]
          },
          {
            username = "ingestion"
            password = random_password.victorialogs_ingest.result
            paths    = ["/insert/.*"]
            # the controller host's own writer, pinned to the root tenant
            headers = ["AccountID: 0", "ProjectID: 0"]
          },
        ]
        # what the machines' write tokens are verified with
        victorialogs_jwt_public_keys = [tls_private_key.victorialogs_signing.public_key_pem]
      }
    }
  })
}
