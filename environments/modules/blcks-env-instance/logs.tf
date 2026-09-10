# Passwords of the two VictoriaLogs accounts, kept in state (like the database
# passwords) so they survive server replacement and stay the single source every
# consumer reads from: the logs server's vmauth config and, later, whatever ships
# the logs from the controller.
resource "random_password" "victorialogs_search" {
  length  = 32
  special = false
}

resource "random_password" "victorialogs_ingest" {
  length  = 32
  special = false
}

# The key the controller signs the machines' write tokens with; its public half
# is what the log store's proxy verifies them against. In state like the
# passwords, so a replaced controller keeps minting tokens the store accepts.
resource "tls_private_key" "victorialogs_signing" {
  algorithm   = "ECDSA"
  ecdsa_curve = "P256"
}

# Ssh, the log store's tls port and the certificate authority's challenge port
# reach the logs server from the internet; the store itself is caddy in front of
# vmauth, so what faces the network is encrypted and authenticated.
resource "hcloud_firewall" "logs" {
  name   = "blcks-${var.name}-logs"
  labels = var.labels

  rule {
    direction  = "in"
    protocol   = "tcp"
    port       = "22"
    source_ips = ["0.0.0.0/0", "::/0"]
  }

  rule {
    direction  = "in"
    protocol   = "icmp"
    source_ips = ["0.0.0.0/0", "::/0"]
  }

  # the log store, behind tls and vmauth: the platform's own machines ship
  # their logs here from outside the private network
  rule {
    direction  = "in"
    protocol   = "tcp"
    port       = "9428"
    source_ips = ["0.0.0.0/0", "::/0"]
  }

  # the certificate authority's http challenge, nothing else answers here
  rule {
    direction  = "in"
    protocol   = "tcp"
    port       = "80"
    source_ips = ["0.0.0.0/0", "::/0"]
  }
}

# Pre-generated host keys, as for the controller: a replaced server comes back
# with the same ssh identity, so the pinned known_hosts stays valid.
resource "tls_private_key" "logs_host_ed25519" {
  algorithm = "ED25519"
}

resource "tls_private_key" "logs_host_rsa" {
  algorithm = "RSA"
  rsa_bits  = 4096
}

resource "hcloud_primary_ip" "logs_ipv4" {
  name        = "blcks-${var.name}-logs-ipv4"
  location    = var.location
  type        = "ipv4"
  auto_delete = false
  labels      = var.labels
}

resource "hcloud_primary_ip" "logs_ipv6" {
  name        = "blcks-${var.name}-logs-ipv6"
  location    = var.location
  type        = "ipv6"
  auto_delete = false
  labels      = var.labels
}

resource "hcloud_server" "logs" {
  name         = "blcks-${var.name}-logs"
  server_type  = local.logs_server_type
  location     = var.location
  image        = var.image
  ssh_keys     = concat([hcloud_ssh_key.blcks.name], var.ssh_keys)
  firewall_ids = [hcloud_firewall.logs.id]

  # see hcloud_server.blcks (a changed user_data replaces the server)
  user_data = join("\n", ["#cloud-config", yamlencode({
    ssh_deletekeys  = true
    ssh_genkeytypes = []
    ssh_keys = {
      ed25519_private = tls_private_key.logs_host_ed25519.private_key_openssh
      ed25519_public  = tls_private_key.logs_host_ed25519.public_key_openssh
      rsa_private     = tls_private_key.logs_host_rsa.private_key_openssh
      rsa_public      = tls_private_key.logs_host_rsa.public_key_openssh
    }
  })])

  labels = merge(var.labels, {
    "blcks-environment" = var.name
  })

  public_net {
    ipv4_enabled = true
    ipv4         = hcloud_primary_ip.logs_ipv4.id
    ipv6_enabled = true
    ipv6         = hcloud_primary_ip.logs_ipv6.id
  }

  # Attached here rather than through a separate hcloud_server_network resource,
  # so the server is created already attached and cloud-init configures the
  # private interface on its first boot. Attaching to a running server leaves the
  # interface without an address until the next reboot, and vmauth binds that
  # address, so it would fail to start.
  network {
    network_id = hcloud_network.this.id
    ip         = local.logs_private_ipv4
  }

  # an address can only be assigned out of a subnet that already exists, and the
  # network reference above does not order against the subnet
  depends_on = [hcloud_network_subnet.this]
}

resource "hcloud_volume" "logs_data" {
  name     = "blcks-${var.name}-logs-data"
  size     = var.logs_volume_size
  location = var.location
  format   = "ext4"

  labels = merge(var.labels, {
    "blcks-environment" = var.name
  })
}

resource "hcloud_volume_attachment" "logs_data" {
  volume_id = hcloud_volume.logs_data.id
  server_id = hcloud_server.logs.id
  automount = false
}
