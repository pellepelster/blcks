# The baseline for every tenant server the controller makes in this project: ssh
# and icmp, nothing else. It attaches by label selector, so hcloud applies it to
# a server the moment the server exists, before the controller reconciles
# anything on it. A service adds what it serves with a firewall of its own, and
# hcloud joins the rules of all firewalls on a server.
#
# Every tenant server carries the label below (ResourceLabelKeys.TENANT_RESOURCE_ID),
# and the platform's own servers do not, so the controller and the logs server
# keep their own firewalls only.
resource "hcloud_firewall" "tenant_servers" {
  name   = "blcks-${var.name}-tenant-servers"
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

  apply_to {
    label_selector = "blcks.de/tenant-resource-id"
  }
}
