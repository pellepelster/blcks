variable "name" {
  description = "Name of the environment; the server is named after it."
  type        = string
}

variable "output_dir" {
  description = "Directory the generated ssh key/config and ansible inventory are written to."
  type        = string
}

variable "server_type" {
  description = "Hetzner server type."
  type        = string
  default     = "cpx12"
}

variable "location" {
  description = "Hetzner location the server is created in."
  type        = string
  default     = "nbg1"
}

variable "image" {
  description = "Image the server boots from. Debian 13 or newer: the containers are deployed as podman quadlets, which need podman 4.4 (Debian 12 ships 4.3)."
  type        = string
  default     = "debian-13"
}

variable "ssh_keys" {
  description = "Names of existing Hetzner SSH keys to authorize in addition to the generated one."
  type        = list(string)
  default     = []
}

variable "volume_size" {
  description = "Size of the data volume attached to the server, in GB."
  type        = number
  default     = 16
}

variable "storage_mount_point" {
  description = "Directory the data volume is mounted at on the server."
  type        = string
  default     = "/storage/data"
}

variable "labels" {
  description = "Labels applied to every resource of the environment."
  type        = map(string)
  default     = {}
}

variable "databases" {
  description = "Application databases provisioned on the server; one login role per database, owning it."
  type        = set(string)
  default     = []
}

variable "dns_zone" {
  description = "Hetzner DNS zone the environment's records are created in; empty disables DNS."
  type        = string
  default     = ""
}

variable "dns_ttl" {
  description = "TTL of the environment's DNS records."
  type        = number
  default     = 300
}
