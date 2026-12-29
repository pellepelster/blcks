locals {
  # The config needs absolute paths, because ssh resolves others from the current directory.
  output_directory = abspath(var.output_directory)
}

resource "local_sensitive_file" "ssh_key" {
  content              = tls_private_key.ssh.private_key_openssh
  filename             = "${local.output_directory}/${var.name}_ed25519"
  file_permission      = "0600"
  directory_permission = "0700"
}

resource "local_file" "ssh_config" {
  content = templatefile("${path.module}/templates/ssh_config.tftpl", {
    name             = var.name
    address          = hcloud_server.this.ipv4_address
    key_file         = local_sensitive_file.ssh_key.filename
    known_hosts_file = "${local.output_directory}/${var.name}_known_hosts"
  })
  filename             = "${local.output_directory}/ssh_config"
  file_permission      = "0600"
  directory_permission = "0700"
}
