output "url" {
  value = "https://${local.hostname}"
}

output "public_ip" {
  value = aws_eip.server.public_ip
}

output "instance_id" {
  value = aws_instance.server.id
}

output "github_deploy_role_arn" {
  value = data.aws_iam_role.github_deploy.arn
}

# Add these in Cloudflare (DNS only), so SES can verify the domain and sign mail with DKIM.
output "dkim_records" {
  value = [
    for token in aws_sesv2_email_identity.domain.dkim_signing_attributes[0].tokens :
    "CNAME  ${token}._domainkey  ->  ${token}.dkim.amazonses.com"
  ]
}
