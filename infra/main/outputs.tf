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
