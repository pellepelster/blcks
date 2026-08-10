variable "frontend_redirect_uris" {
  description = "Valid redirect uris (and post-logout redirect uris) of the frontend client."
  type        = list(string)
  default     = ["http://localhost:4200/*"]
}

variable "frontend_web_origins" {
  description = "Allowed web origins of the frontend client."
  type        = list(string)
  default     = ["http://localhost:4200"]
}

variable "smtp_host" {
  description = "SMTP host realm mail is sent through; empty leaves the realm without mail."
  type        = string
  default     = "mailpit"
}

variable "smtp_port" {
  description = "SMTP port on smtp_host."
  type        = string
  default     = "1025"
}

variable "smtp_from" {
  description = "From address of realm mail."
  type        = string
  default     = "no-reply@blcks.local"
}

variable "smtp_user" {
  description = "SMTP auth username; empty sends without authentication (e.g. the local Mailpit)."
  type        = string
  default     = ""
}

variable "smtp_password" {
  description = "SMTP auth password."
  type        = string
  default     = ""
  sensitive   = true
}

variable "smtp_ssl" {
  description = "Whether smtp_host speaks implicit TLS (e.g. an smtps port)."
  type        = bool
  default     = false
}
