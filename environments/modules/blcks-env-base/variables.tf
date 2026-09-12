variable "databases" {
  description = "Databases the environment holds, one owner role and one generated password each; blcks-env-instance takes both back for the inventory."
  type        = set(string)
  default     = []
}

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
  description = "Whether this is the production environment. Only the image repositories read it, which a prod environment does not let terraform empty."
  type        = bool
}
