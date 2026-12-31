#!/bin/sh
# PocketOS single-file build (stock kernel + systemd EFI stub).
#
# Produces ../pocketos.efi: ONE UEFI program that contains
#   - the Linux kernel (the stock Ubuntu kernel from the 'linux-image-generic'
#     package, which boots on ordinary PCs and in QEMU), and
#   - the PocketOS root filesystem as an initramfs (BusyBox + tools).
# The UEFI firmware runs it directly from EFI/BOOT/BOOTX64.EFI. No GRUB and no
# separate bootloader are needed.
#
# Runs on Ubuntu 24.04 (needs: busybox build deps, gcc, binutils, cpio, the
# 'systemd-boot-efi' package for the EFI stub, and a kernel in /boot).
set -e

HERE=$(cd "$(dirname "$0")" && pwd)
ROOT=$(cd "$HERE/.." && pwd)
BUILD=$ROOT/build
BUSYBOX_TAG=1_36_1
JOBS=$(nproc 2>/dev/null || echo 2)

log() { printf '\n== %s\n' "$*"; }

# ---- 1. static BusyBox -----------------------------------------------------
log "BusyBox $BUSYBOX_TAG (static)"
mkdir -p "$BUILD"
cd "$BUILD"
if [ ! -d busybox ]; then
    git clone --depth 1 --branch "$BUSYBOX_TAG" --single-branch \
        https://github.com/mirror/busybox.git busybox
fi
cd busybox
if [ ! -f .config ]; then
    make defconfig >/dev/null
    sed -i 's/^# CONFIG_STATIC is not set$/CONFIG_STATIC=y/' .config
    sed -i 's/^CONFIG_TC=y$/# CONFIG_TC is not set/' .config
    make oldconfig </dev/null >/dev/null
fi
make -j"$JOBS" >/dev/null
cd "$BUILD"

# ---- 2. root filesystem ----------------------------------------------------
log "root filesystem"
rm -rf rootfs
mkdir -p rootfs
cp -a "$HERE/rootfs/." rootfs/
(cd busybox && make install CONFIG_PREFIX="$BUILD/rootfs" >/dev/null)
cd rootfs
mkdir -p dev proc sys tmp run var/log var/run var/tmp var/lock var/lib \
         var/spool mnt media opt srv root home/user lib usr/share/udhcpc
chmod +x init usr/bin/* usr/share/udhcpc/default.script
cd "$BUILD"
for app in sysinfo snake life; do
    gcc -static -O2 -o rootfs/usr/bin/$app "$HERE/apps/$app.c"
done
python3 "$HERE/mkcpio.py" rootfs rootfs.cpio.gz

# ---- 3. kernel + EFI stub ---------------------------------------------------
log "kernel and EFI stub"
# Prefer the generic (desktop/laptop) flavour over cloud flavours.
KERNEL=$(ls /boot/vmlinuz-*-generic 2>/dev/null | sort -V | tail -n 1)
[ -n "$KERNEL" ] || KERNEL=$(ls /boot/vmlinuz-* 2>/dev/null | sort -V | tail -n 1)
[ -n "$KERNEL" ] || { echo "no kernel found in /boot (install linux-image-generic)"; exit 1; }
STUB=$(ls /usr/lib/systemd/boot/efi/linuxx64.efi.stub 2>/dev/null \
       || ls /usr/lib/systemd/boot/efi/linuxx64.efi.stub.* 2>/dev/null | head -n 1)
[ -n "$STUB" ] || { echo "EFI stub not found (install systemd-boot-efi)"; exit 1; }
echo "kernel: $KERNEL"
echo "stub:   $STUB"

printf 'PRETTY_NAME="PocketOS 1.1"\nID=pocketos\nVERSION_ID=1.1\n' > osrel.txt
printf 'console=ttyS0,115200 console=tty0 loglevel=5\n' > cmdline.txt
sudo cp "$KERNEL" vmlinuz && sudo chown "$(id -u):$(id -g)" vmlinuz

# Bundle everything into one PE file: stub + kernel + initramfs + cmdline.
# Let objcopy place the new sections after the stub's own sections. Forcing
# absolute VMAs (e.g. 0x2000000) produced an image the firmware cannot map.
objcopy \
    --add-section .osrel=osrel.txt \
    --add-section .cmdline=cmdline.txt \
    --add-section .linux=vmlinuz \
    --add-section .initrd=rootfs.cpio.gz \
    "$STUB" "$ROOT/pocketos.efi"
objdump -p "$ROOT/pocketos.efi" | grep -E "ImageBase|SectionAlignment|FileAlignment|SizeOfImage|SizeOfHeaders" || true
objdump -h "$ROOT/pocketos.efi" | sed -n '1,40p' || true

cp "$ROOT/pocketos.efi" "$ROOT/BOOTX64.EFI"
log "done"
ls -lh "$ROOT/pocketos.efi"
