#!/usr/bin/env bash
set -euo pipefail

ASSETS_DIR="app/src/main/assets"
OUT_TAR_GZ="$ASSETS_DIR/linux-rootfs.tar.gz"
mkdir -p "$ASSETS_DIR"

WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

echo "1/4 Creating arm64 Debian Bookworm + Node 22 container..."
CID=$(docker create --platform linux/arm64 node:22-bookworm-slim /bin/bash -c '
  set -e
  export DEBIAN_FRONTEND=noninteractive
  apt-get update
  apt-get install -y --no-install-recommends \
    git openssh-client default-mysql-client redis-tools bash curl ca-certificates
  apt-get clean
  rm -rf /var/lib/apt/lists/* /tmp/*
  printf "nameserver 8.8.8.8\nnameserver 1.1.1.1\n" > /etc/resolv.conf
  mkdir -p /root/workspace /var/lib/dsh-app/empty /var/lib/dsh-app/shm
')

echo "2/4 Installing apt CLI tools inside arm64 container..."
docker start -a "$CID"

echo "3/4 Exporting rootfs to x86_64 host (native speed)..."
ROOTFS="$WORK/rootfs"
mkdir -p "$ROOTFS"
docker export "$CID" | tar -x -C "$ROOTFS"
docker rm -f "$CID" >/dev/null

echo "4/4 Installing @deepseek-ai/dsh natively on x86_64 for arm64 target & packing..."
npm install \
  --prefix "$ROOTFS/usr/local" \
  -g @deepseek-ai/dsh@0.2.2-rc.5 \
  --cpu=arm64 \
  --os=linux \
  --no-audit \
  --no-fund

test -e "$ROOTFS/usr/local/bin/dsh"
rm -rf "$ROOTFS/root/.npm" "$ROOTFS/etc/hosts" "$ROOTFS/etc/hostname" "$ROOTFS/etc/mtab"

tar -czf "$OUT_TAR_GZ" -C "$ROOTFS" .
ls -lh "$OUT_TAR_GZ"
