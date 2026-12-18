#!/bin/bash
# First boot only (cloud-init). Installs Docker + the Compose plugin, adds swap and creates /opt/ledger.
# The app files (Compose file, Caddyfile, scripts) are put there by the deploy, not here.
set -euxo pipefail

dnf install -y docker
systemctl enable --now docker
usermod -aG docker ec2-user

mkdir -p /usr/local/lib/docker/cli-plugins
curl -fsSL -o /usr/local/lib/docker/cli-plugins/docker-compose \
  https://github.com/docker/compose/releases/latest/download/docker-compose-linux-aarch64
chmod +x /usr/local/lib/docker/cli-plugins/docker-compose

# 2 GB of swap: the instance has 2 GB of RAM for Postgres, the JVM, nginx and Caddy.
if [ ! -f /swapfile ]; then
  dd if=/dev/zero of=/swapfile bs=1M count=2048
  chmod 600 /swapfile
  mkswap /swapfile
  echo '/swapfile none swap defaults 0 0' >> /etc/fstab
fi
swapon -a

mkdir -p /opt/ledger
