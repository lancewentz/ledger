terraform {
  required_version = ">= 1.10"
  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "~> 6.0"
    }
    random = {
      source  = "hashicorp/random"
      version = "~> 3.6"
    }
  }
  # Partial config: the bucket name comes from the bootstrap stack at init (see infra/README.md).
  backend "s3" {
    key          = "ledger/main.tfstate"
    region       = "us-east-2"
    encrypt      = true
    use_lockfile = true
  }
}

provider "aws" {
  region = var.region
  default_tags {
    tags = { Project = "ledger" }
  }
}

variable "region" {
  type    = string
  default = "us-east-2"
}

variable "instance_type" {
  description = "Free-plan eligible ARM instance; 2 GB holds Postgres + the JVM (heap capped in Compose)"
  type        = string
  default     = "t4g.small"
}

variable "mail_address" {
  description = "SES identity: the app sends from this address, and in the SES sandbox can only send to it"
  type        = string
  default     = "lance@wentz.com"
}

data "aws_caller_identity" "current" {}
data "aws_region" "current" {}
