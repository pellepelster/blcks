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

variable "network_ip_range" {
  description = "IP range of the environment's private network."
  type        = string
  default     = "10.0.0.0/16"
}

variable "network_subnet_ip_range" {
  description = "IP range the servers take their private addresses from; must be inside network_ip_range."
  type        = string
  default     = "10.0.1.0/24"
}

variable "network_zone" {
  description = "Hetzner network zone of the private subnet; must contain var.location (nbg1/fsn1/hel1 are eu-central)."
  type        = string
  default     = "eu-central"
}

variable "logs_server_type" {
  description = "Hetzner server type of the logs server; empty uses server_type."
  type        = string
  default     = ""
}

variable "logs_volume_size" {
  description = "Size of the data volume holding the ingested logs, in GB."
  type        = number
  default     = 32
}

variable "aws_region" {
  description = "Region of the backup bucket and the image repositories; blcks-base's aws_region."
  type        = string
}

variable "backup_bucket" {
  description = "Bucket pgBackRest writes the database backups to; blcks-base's backup_bucket."
  type        = string
}

variable "backup_access_key_id" {
  description = "Access key pgBackRest reads and writes the backup bucket with; blcks-base's backup_access_key_id."
  type        = string
}

variable "backup_secret_access_key" {
  description = "Secret of backup_access_key_id."
  type        = string
  sensitive   = true
}

variable "keycloak_repository_url" {
  description = "ECR repository the Keycloak image is pulled from; blcks-base's keycloak_repository_url."
  type        = string
}

variable "controller_repository_url" {
  description = "ECR repository the controller image is pulled from; blcks-base's controller_repository_url."
  type        = string
}

variable "server_access_key_id" {
  description = "Access key the server pulls its images with; blcks-base's server_access_key_id."
  type        = string
}

variable "server_secret_access_key" {
  description = "Secret of server_access_key_id."
  type        = string
  sensitive   = true
}
