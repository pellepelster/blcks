variable "frontend_redirect_uris" {
  description = "Valid redirect uris (and post-logout redirect uris) of the frontend client."
  type        = list(string)
  default     = ["http://localhost:4200/*"]
}

variable "console_url" {
  description = "Address of the console. The login pages link back to it, such as the error page."
  type        = string
  default     = "http://localhost:4200"
}

variable "frontend_web_origins" {
  description = "Allowed web origins of the frontend client."
  type        = list(string)
  default     = ["http://localhost:4200"]
}

variable "action_token_lifespan" {
  description = "How long the link of a registration or a password reset stays valid."
  type        = string
  default     = "1h"
}

variable "console_session_idle_timeout" {
  description = "How long a console sign-in (the realm SSO session) may go unused before it ends."
  type        = string
  default     = "8h"
}

variable "console_session_max_lifespan" {
  description = "The longest a console sign-in (the realm SSO session) lives, however busy."
  type        = string
  default     = "168h"
}

variable "cli_session_idle_timeout" {
  description = "How long a CLI sign-in (an offline session) may go unused before it ends. Three days carries a person over a weekend."
  type        = string
  default     = "72h"
}

variable "cli_session_max_lifespan" {
  description = "The longest a CLI sign-in (an offline session) lives before the person signs in again."
  type        = string
  default     = "720h"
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

variable "events_expiration" {
  description = "How long, in seconds, the realm keeps user events (sign-ins, failed sign-ins, password resets). The default is 30 days."
  type        = number
  default     = 2592000
}
