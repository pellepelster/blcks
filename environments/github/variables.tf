# One variable per pass entry, named after the path like bin/pass-secret names its
# environment variable. The env:github:tf task hands them in as TF_VAR_<NAME>.

variable "AWS_PELLE_BLCKS_DEV_ADMIN_ACCESS_KEY" {
  type      = string
  sensitive = true
}

variable "AWS_PELLE_BLCKS_DEV_ADMIN_SECRET_ACCESS_KEY" {
  type      = string
  sensitive = true
}

variable "AWS_PELLE_BLCKS_PROD_ADMIN_ACCESS_KEY" {
  type      = string
  sensitive = true
}

variable "AWS_PELLE_BLCKS_PROD_ADMIN_SECRET_ACCESS_KEY" {
  type      = string
  sensitive = true
}

variable "HETZNER_BLCKS_DEV_HCLOUD_API_TOKEN" {
  type      = string
  sensitive = true
}

variable "HETZNER_BLCKS_PROD_HCLOUD_API_TOKEN" {
  type      = string
  sensitive = true
}

variable "SCALEWAY_SOLIDBLOCKS_DE_BLCKS_DEV_ACCESS_KEY_ID" {
  type      = string
  sensitive = true
}

variable "SCALEWAY_SOLIDBLOCKS_DE_BLCKS_DEV_SECRET_KEY" {
  type      = string
  sensitive = true
}

variable "SCALEWAY_SOLIDBLOCKS_DE_BLCKS_DEV_PROJECT_ID" {
  type      = string
  sensitive = true
}

variable "SCALEWAY_SOLIDBLOCKS_DE_BLCKS_PROD_ACCESS_KEY_ID" {
  type      = string
  sensitive = true
}

variable "SCALEWAY_SOLIDBLOCKS_DE_BLCKS_PROD_SECRET_KEY" {
  type      = string
  sensitive = true
}

variable "SCALEWAY_SOLIDBLOCKS_DE_BLCKS_PROD_PROJECT_ID" {
  type      = string
  sensitive = true
}

variable "SCALEWAY_SOLIDBLOCKS_DE_ORGANIZATION_ID" {
  type      = string
  sensitive = true
}
