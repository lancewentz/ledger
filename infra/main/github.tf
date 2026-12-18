# What the GitHub deploy role (created in infra/bootstrap) may do: run shell commands on this one server through
# SSM, and read the results. Used by the CI deploy job (Phase 8 step 4).

data "aws_iam_role" "github_deploy" {
  name = "ledger-github-deploy"
}

data "aws_iam_policy_document" "github_deploy" {
  statement {
    actions = ["ssm:SendCommand"]
    resources = [
      aws_instance.server.arn,
      "arn:aws:ssm:${var.region}::document/AWS-RunShellScript",
    ]
  }
  statement {
    actions   = ["ssm:GetCommandInvocation", "ssm:ListCommandInvocations"]
    resources = ["*"]
  }
}

resource "aws_iam_role_policy" "github_deploy" {
  name   = "deploy-to-ledger-server"
  role   = data.aws_iam_role.github_deploy.id
  policy = data.aws_iam_policy_document.github_deploy.json
}
