#!/bin/bash
# Starts or updates the app on the server. Run as root from /opt/ledger, which holds the files from deploy/
# (docker-compose.prod.yml saved as docker-compose.yml). Usage: ledger-up.sh <image-tag>
# Writes .env from SSM Parameter Store (/ledger/*), installs the nightly reset timer, pulls the images for the tag
# and starts everything. Never prints secret values.
set -euo pipefail
cd /opt/ledger

tag="${1:?usage: ledger-up.sh <image-tag>}"

imds_token=$(curl -fsS -X PUT http://169.254.169.254/latest/api/token \
  -H "X-aws-ec2-metadata-token-ttl-seconds: 60")
region=$(curl -fsS -H "X-aws-ec2-metadata-token: $imds_token" \
  http://169.254.169.254/latest/meta-data/placement/region)

param() {
  aws ssm get-parameter --region "$region" --name "/ledger/$1" --with-decryption \
    --query Parameter.Value --output text
}

# Plain assignments, so a failed lookup stops the script (set -e ignores failures inside a heredoc).
hostname=$(param hostname)
site_domain=$(param site-domain)
old_hostname=$(param old-hostname)
app_base_url=$(param app-base-url)
db_password=$(param db-password)
jwt_secret=$(param jwt-secret)
mail_host=$(param mail-host)
mail_port=$(param mail-port)
smtp_username=$(param smtp-username)
smtp_password=$(param smtp-password)
mail_from=$(param mail-from)

umask 077
cat > .env.new <<EOF
LEDGER_IMAGE_TAG='$tag'
LEDGER_HOSTNAME='$hostname'
LEDGER_SITE_DOMAIN='$site_domain'
LEDGER_OLD_HOSTNAME='$old_hostname'
LEDGER_APP_BASE_URL='$app_base_url'
LEDGER_DB_PASSWORD='$db_password'
LEDGER_JWT_SECRET='$jwt_secret'
LEDGER_MAIL_HOST='$mail_host'
LEDGER_MAIL_PORT='$mail_port'
LEDGER_MAIL_USERNAME='$smtp_username'
LEDGER_MAIL_PASSWORD='$smtp_password'
LEDGER_MAIL_FROM='$mail_from'
EOF
mv .env.new .env

install -m 644 ledger-reset.service ledger-reset.timer /etc/systemd/system/
systemctl daemon-reload
systemctl enable --now ledger-reset.timer

docker compose pull --quiet
docker compose up -d --wait --wait-timeout 300 --remove-orphans
# The Caddyfile is mounted, so a changed one doesn't recreate the container: reload it (graceful, no downtime).
docker compose exec -T caddy caddy reload --config /etc/caddy/Caddyfile
docker image prune -f > /dev/null
echo "ledger is up with images $tag"
