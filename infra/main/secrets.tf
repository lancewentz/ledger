# Runtime settings for the server, read from SSM Parameter Store at deploy time (never stored in git or GitHub).
# The generated secrets also live in the Terraform state, which is a private, encrypted, versioned S3 bucket.

resource "random_password" "jwt_secret" {
  length  = 64
  special = false
}

resource "random_password" "db_password" {
  length  = 32
  special = false
}

locals {
  secure_parameters = {
    "jwt-secret"    = random_password.jwt_secret.result
    "db-password"   = random_password.db_password.result
    "smtp-username" = aws_iam_access_key.ses_smtp.id
    "smtp-password" = aws_iam_access_key.ses_smtp.ses_smtp_password_v4
  }
  plain_parameters = {
    "app-base-url" = "https://${local.hostname}"
    "hostname"     = local.hostname
    "site-domain"  = var.domain
    "old-hostname" = local.old_hostname
    "mail-host"    = "email-smtp.${var.region}.amazonaws.com"
    "mail-port"    = "587"
    "mail-from"    = "noreply@${var.domain}"
  }
}

resource "aws_ssm_parameter" "secure" {
  for_each = local.secure_parameters
  name     = "/ledger/${each.key}"
  type     = "SecureString"
  value    = each.value
}

resource "aws_ssm_parameter" "plain" {
  for_each = local.plain_parameters
  name     = "/ledger/${each.key}"
  type     = "String"
  value    = each.value
}
