# SES in the sandbox: one verified address, used as both sender and (the only allowed) recipient.
# Creating the identity makes AWS email a confirmation link to that address.
# Spring's mail sender speaks SMTP only, so it needs SMTP credentials, which SES derives from an IAM user's access
# key. The user can only send, and only as this identity.

resource "aws_sesv2_email_identity" "sender" {
  email_identity = var.mail_address
}

resource "aws_iam_user" "ses_smtp" {
  name = "ledger-ses-smtp"
}

data "aws_iam_policy_document" "ses_send" {
  statement {
    actions   = ["ses:SendRawEmail", "ses:SendEmail"]
    resources = [aws_sesv2_email_identity.sender.arn]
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
