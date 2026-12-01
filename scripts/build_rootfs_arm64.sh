#!/usr/bin/env bash
set -euo pipefail

ALPINE_URL="https://dl-cdn.alpinelinux.org/alpine/v3.20/releases/aarch64/alpine-minirootfs-3.20.3-aarch64.tar.gz"
ASSETS_DIR="app/src/main/assets"
OUT_TAR_GZ="$ASSETS_DIR/linux-rootfs.tar.gz"

mkdir -p "$ASSETS_DIR"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

ROOTFS="$WORK/rootfs"
mkdir -p "$ROOTFS"

echo "Downloading Alpine Linux 3.20 aarch64 minirootfs..."
curl -fsSL "$ALPINE_URL" -o "$WORK/alpine.tar.gz"
tar -xzf "$WORK/alpine.tar.gz" -C "$ROOTFS"

echo "Configuring DNS and qemu-aarch64-static..."
printf "nameserver 8.8.8.8\nnameserver 1.1.1.1\n" > "$ROOTFS/etc/resolv.conf"
cp /usr/bin/qemu-aarch64-static "$ROOTFS/usr/bin/qemu-aarch64-static"
chmod +x "$ROOTFS/usr/bin/qemu-aarch64-static"

echo "Installing Node.js, CLI tools, and @deepseek-ai/dsh inside arm64 rootfs..."
sudo chroot "$ROOTFS" /usr/bin/qemu-aarch64-static /bin/sh -c '
  set -e
  apk update
  apk add --no-cache nodejs npm git openssh-client mysql-client redis bash curl python3 ca-certificates
  npm install -g @deepseek-ai/dsh --no-audit --no-fund
  npm cache clean --force
  rm -rf /var/cache/apk/* /root/.npm /tmp/*
'

rm -f "$ROOTFS/usr/bin/qemu-aarch64-static"
mkdir -p "$ROOTFS/root/workspace" "$ROOTFS/var/lib/dsh-app/empty" "$ROOTFS/var/lib/dsh-app/shm"

echo "Packing prebuilt rootfs into $OUT_TAR_GZ..."
tar -czf "$OUT_TAR_GZ" -C "$ROOTFS" .
ls -lh "$OUT_TAR_GZ"
