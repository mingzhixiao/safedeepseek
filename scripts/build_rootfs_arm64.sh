#!/usr/bin/env bash
set -euo pipefail

ASSETS_DIR="app/src/main/assets"
OUT_TAR_GZ="$ASSETS_DIR/linux-rootfs.tar.gz"
mkdir -p "$ASSETS_DIR"

echo "Building arm64 Debian Bookworm + Node 22 + @deepseek-ai/dsh rootfs via Docker..."
docker run --rm --platform linux/arm64 \
  -v "$PWD/$ASSETS_DIR:/out" \
  node:22-bookworm-slim /bin/bash -c '
    set -e
    export DEBIAN_FRONTEND=noninteractive
    apt-get update
    apt-get install -y --no-install-recommends \
      git openssh-client default-mysql-client redis-tools bash curl python3 ca-certificates
    npm install -g @deepseek-ai/dsh@0.2.2-rc.5 --no-audit --no-fund
    which dsh
    npm cache clean --force
    apt-get clean
    rm -rf /var/lib/apt/lists/* /root/.npm /tmp/*
    printf "nameserver 8.8.8.8\nnameserver 1.1.1.1\n" > /etc/resolv.conf
    mkdir -p /root/workspace /var/lib/dsh-app/empty /var/lib/dsh-app/shm
    tar --exclude=./out --exclude=./proc --exclude=./sys --exclude=./dev --exclude=./etc/hosts --exclude=./etc/hostname --exclude=./etc/mtab -czf /out/linux-rootfs.tar.gz -C / .
  '

ls -lh "$OUT_TAR_GZ"
