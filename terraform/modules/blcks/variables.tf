variable "name" {
  description = "Name of the server, and of everything that belongs to it"
  type        = string

  validation {
    condition     = can(regex("^[a-z]([a-z0-9-]{0,61}[a-z0-9])?$", var.name))
    error_message = "The name can only have the characters a-z, 0-9 and -, starts with a letter and does not end with -."
  }
}

variable "location" {
  description = "Where the server is, e.g. nbg1, fsn1 or hel1"
  type        = string
  default     = "nbg1"
}

variable "server_type" {
  description = "Has to be an x86 type, because blcks is only released for x86_64"
  type        = string
  default     = "cx23"
}

variable "image" {
  type    = string
  default = "debian-13"
}

variable "data_disk_size" {
  description = "In GB. Can be increased later, but not decreased"
  type        = number
  default     = 10

  validation {
    condition     = var.data_disk_size >= 10 && var.data_disk_size <= 10240
    error_message = "The data disk can have 10 to 10240 GB."
  }
}

variable "ssh_allowed_ips" {
  description = "Networks that can reach the SSH port"
  type        = list(string)
  default     = ["0.0.0.0/0", "::/0"]
}

variable "output_directory" {
  description = "Where the SSH key and the SSH config are written to. Has a private key, so it must not be committed"
  type        = string
}
