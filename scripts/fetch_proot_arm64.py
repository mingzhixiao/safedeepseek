#!/usr/bin/env python3
"""Fetch Termux arm64 proot + libtalloc into app/src/main/jniLibs/arm64-v8a/."""
import io
import os
import re
import subprocess
import tempfile
import urllib.request

BASE_URL = "https://packages.termux.dev/apt/termux-main/"
PACKAGES_URL = BASE_URL + "dists/stable/main/binary-aarch64/Packages"
OUT_DIR = os.path.join("app", "src", "main", "jniLibs", "arm64-v8a")


def parse_packages(text: str) -> dict[str, str]:
    result = {}
    pkg = None
    filename = None
    for line in text.splitlines():
        if line.startswith("Package: "):
            pkg = line.split(": ", 1)[1].strip()
        elif line.startswith("Filename: "):
            filename = line.split(": ", 1)[1].strip()
        elif line == "":
            if pkg in ("proot", "libtalloc") and filename:
                result[pkg] = filename
            pkg, filename = None, None
    return result


def main() -> None:
    os.makedirs(OUT_DIR, exist_ok=True)
    print("Fetching Termux aarch64 package index...")
    with urllib.request.urlopen(PACKAGES_URL, timeout=30) as resp:
        index_text = resp.read().decode("utf-8", errors="replace")

    pkgs = parse_packages(index_text)
    if "proot" not in pkgs or "libtalloc" not in pkgs:
        raise RuntimeError(f"Could not find proot/libtalloc in index: {pkgs}")

    with tempfile.TemporaryDirectory() as tmp:
        for name in ("proot", "libtalloc"):
            deb_url = BASE_URL + pkgs[name]
            deb_path = os.path.join(tmp, f"{name}.deb")
            print(f"Downloading {deb_url}...")
            urllib.request.urlretrieve(deb_url, deb_path)
            extract_dir = os.path.join(tmp, name)
            os.makedirs(extract_dir, exist_ok=True)
            subprocess.run(["dpkg-deb", "-x", deb_path, extract_dir], check=True)

        proot_bin = os.path.join(tmp, "proot", "data/data/com.termux/files/usr/bin/proot")
        loader_bin = os.path.join(tmp, "proot", "data/data/com.termux/files/usr/libexec/proot/loader")
        lib_dir = os.path.join(tmp, "libtalloc", "data/data/com.termux/files/usr/lib")

        talloc_so = None
        for f in os.listdir(lib_dir):
            if re.match(r"libtalloc\.so\.2\.\d+", f):
                talloc_so = os.path.join(lib_dir, f)
                break

        if not os.path.isfile(proot_bin) or not talloc_so:
            raise RuntimeError("Expected proot or libtalloc.so binary not found in deb")

        with open(proot_bin, "rb") as src, open(os.path.join(OUT_DIR, "libproot.so"), "wb") as dst:
            data = src.read()
            # Replace DT_NEEDED libtalloc.so.2 -> libtalloc.so (same length? pad with \x00!)
            data = data.replace(b"libtalloc.so.2\x00", b"libtalloc.so\x00\x00\x00")
            dst.write(data)

        if os.path.isfile(loader_bin):
            with open(loader_bin, "rb") as src, open(os.path.join(OUT_DIR, "libproot-loader.so"), "wb") as dst:
                dst.write(src.read())

        with open(talloc_so, "rb") as src, open(os.path.join(OUT_DIR, "libtalloc.so"), "wb") as dst:
            dst.write(src.read())

        for fn in os.listdir(OUT_DIR):
            os.chmod(os.path.join(OUT_DIR, fn), 0o755)
        print("Bundled arm64 jniLibs:", os.listdir(OUT_DIR))


if __name__ == "__main__":
    main()
