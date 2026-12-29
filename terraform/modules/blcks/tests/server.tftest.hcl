# Creates nothing at Hetzner. The key and the files are real, and are deleted after the test.
mock_provider "hcloud" {
  mock_resource "hcloud_ssh_key" {
    defaults = { id = "1" }
  }
  mock_resource "hcloud_firewall" {
    defaults = { id = "2" }
  }
  mock_resource "hcloud_server" {
    defaults = { id = "3", ipv4_address = "192.0.2.1" }
  }
  mock_resource "hcloud_volume" {
    defaults = { id = "4" }
  }
}

variables {
  name             = "blcks-test"
  output_directory = "./tests/output"
}

run "writes_the_key_and_the_config" {
  assert {
    condition     = startswith(file(local_sensitive_file.ssh_key.filename), "-----BEGIN OPENSSH PRIVATE KEY-----")
    error_message = "the private key is missing"
  }
  assert {
    condition     = local_sensitive_file.ssh_key.file_permission == "0600"
    error_message = "others can read the private key"
  }
  assert {
    condition = alltrue([for line in [
      "Host blcks-test",
      "HostName 192.0.2.1",
      "IdentityFile \"${abspath("./tests/output")}/blcks-test_ed25519\"",
    ] : strcontains(file(output.ssh_config_file), line)])
    error_message = "the SSH config is not correct"
  }
  assert {
    condition     = toset([for rule in hcloud_firewall.this.rule : rule.port if rule.protocol != "icmp"]) == toset(["22", "80", "443"])
    error_message = "only SSH, HTTP and HTTPS can be reachable"
  }
  assert {
    condition     = output.data_directory == "/mnt/HC_Volume_4" && hcloud_volume_attachment.data.volume_id == 4
    error_message = "the data disk is not attached"
  }
  assert {
    condition     = yamldecode(file(output.ansible_inventory_file)).blcks.hosts["blcks-test"].blcks_data_disk == output.data_directory
    error_message = "the inventory does not have the server with its data disk"
  }
  assert {
    condition     = hcloud_volume.data.delete_protection
    error_message = "the data disk can be deleted by mistake"
  }
}

run "rejects_wrong_names" {
  command = plan
  variables {
    name = "Blcks_1"
  }
  expect_failures = [var.name]
}
