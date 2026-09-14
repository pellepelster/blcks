terraform {
  required_version = ">= 1.5"

  # Same bucket as the dev stacks; the secrets end up in the state, so it stays encrypted.
  backend "s3" {
    bucket  = "blcks-dev-terraform-state"
    key     = "environments/github/terraform.tfstate"
    region  = "eu-central-1"
    encrypt = true
  }

  required_providers {
    github = {
      source  = "integrations/github"
      version = "~> 6.0"
    }
  }
}

# Authenticates with GITHUB_TOKEN; the env:github:tf task takes it from the gh login when unset.
provider "github" {
  owner = "pellepelster"
}
