# One-time setup (DESIGN.md §10, Phase 8): the S3 bucket that holds the main stack's Terraform state, and the role
# GitHub Actions assumes over OIDC to deploy. Applied once by hand; its own state stays local (git-ignored).
# The role starts with no permissions: the main stack (infra/main) attaches a policy scoped to the server.

terraform {
  required_version = ">= 1.10"
  required_providers {
    aws = {
      source  = "hashicorp/aws"
      version = "~> 6.0"
    }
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

# The repository uses GitHub's immutable OIDC subject, which carries the owner and repository ids, so a renamed or
# re-created repository can't inherit the role. Check it with:
#   gh api repos/<owner>/<repo>/actions/oidc/customization/sub   (field sub_claim_prefix)
variable "github_sub_prefix" {
  description = "OIDC sub claim prefix of the repository allowed to deploy"
  type        = string
  default     = "repo:lancewentz@282450962/ledger@1465719362"
}

data "aws_caller_identity" "current" {}

# --- Terraform state bucket ---

resource "aws_s3_bucket" "state" {
  bucket = "ledger-tfstate-${data.aws_caller_identity.current.account_id}"
}

resource "aws_s3_bucket_versioning" "state" {
  bucket = aws_s3_bucket.state.id
  versioning_configuration {
    status = "Enabled"
  }
}

resource "aws_s3_bucket_server_side_encryption_configuration" "state" {
  bucket = aws_s3_bucket.state.id
  rule {
    apply_server_side_encryption_by_default {
      sse_algorithm = "AES256"
    }
  }
}

resource "aws_s3_bucket_public_access_block" "state" {
  bucket                  = aws_s3_bucket.state.id
  block_public_acls       = true
  block_public_policy     = true
  ignore_public_acls      = true
  restrict_public_buckets = true
}

# --- GitHub Actions OIDC ---

resource "aws_iam_openid_connect_provider" "github" {
  url            = "https://token.actions.githubusercontent.com"
  client_id_list = ["sts.amazonaws.com"]
}

data "aws_iam_policy_document" "github_trust" {
  statement {
    actions = ["sts:AssumeRoleWithWebIdentity"]
    principals {
      type        = "Federated"
      identifiers = [aws_iam_openid_connect_provider.github.arn]
    }
    condition {
      test     = "StringEquals"
      variable = "token.actions.githubusercontent.com:aud"
      values   = ["sts.amazonaws.com"]
    }
    # Only workflow runs on main may deploy; pull requests and other branches can't assume the role.
    condition {
      test     = "StringEquals"
      variable = "token.actions.githubusercontent.com:sub"
      values   = ["${var.github_sub_prefix}:ref:refs/heads/main"]
    }
  }
}

resource "aws_iam_role" "github_deploy" {
  name                 = "ledger-github-deploy"
  assume_role_policy   = data.aws_iam_policy_document.github_trust.json
  max_session_duration = 3600
}

output "state_bucket" {
  value = aws_s3_bucket.state.bucket
}

output "github_deploy_role_arn" {
  value = aws_iam_role.github_deploy.arn
}
