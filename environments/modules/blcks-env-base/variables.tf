variable "name" {
  description = "Name of the environment; the mail domain's Scaleway resources are named after it."
  type        = string
}

variable "dns_zone" {
  description = "Hetzner DNS zone of the environment; mail is sent from mail.<dns_zone>."
  type        = string
}

variable "scaleway_project_id" {
  description = "Scaleway project the mail domain is created in."
  type        = string
}

variable "labels" {
  description = "Tags applied to every AWS resource of the environment."
  type        = map(string)
  default     = {}
}

variable "prod" {
  description = "this env is a prod env"
}
