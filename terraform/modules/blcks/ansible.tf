resource "local_file" "ansible_inventory" {
  content = yamlencode({
    blcks = {
      hosts = {
        (var.name) = {
          ansible_ssh_common_args = "-F '${local_file.ssh_config.filename}'"
          blcks_data_disk         = "/mnt/HC_Volume_${hcloud_volume_attachment.data.volume_id}"
        }
      }
    }
  })
  filename             = "${local.output_directory}/inventory.yml"
  file_permission      = "0600"
  directory_permission = "0700"
}
