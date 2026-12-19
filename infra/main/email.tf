# SES in the sandbox: the app sends from noreply@<domain>, and only to verified addresses (mail_address).
# The domain identity verifies through DKIM: add the three CNAME records from the dkim_records output in Cloudflare.
# Creating the address identity makes AWS email a confirmation link to that address.
# Spring's mail sender speaks SMTP only, so it needs SMTP credentials, which SES derives from an IAM user's access
# key. The user can only send, and only as these identities.

resource "aws_sesv2_email_identity" "sender" {
  email_identity = var.mail_address
}

resource "aws_sesv2_email_identity" "domain" {
  email_identity = var.domain
}

resource "aws_iam_user" "ses_smtp" {
  name = "ledger-ses-smtp"
}

data "aws_iam_policy_document" "ses_send" {
  statement {
    actions   = ["ses:SendRawEmail", "ses:SendEmail"]
    resources = [aws_sesv2_email_identity.sender.arn, aws_sesv2_email_identity.domain.arn]
  }
}

resource "aws_iam_user_policy" "ses_send" {
  name   = "send-as-ledger-identity"
  user   = aws_iam_user.ses_smtp.name
  policy = data.aws_iam_policy_document.ses_send.json
}

resource "aws_iam_access_key" "ses_smtp" {
  user = aws_iam_user.ses_smtp.name
}
