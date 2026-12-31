#!/bin/sh
# PocketOS - one-shot build script
#
#   ./build.sh
#
# Produces ../pocketos.efi and ../BOOTX64.EFI
#
# Requirements (Debian/Ubuntu): gcc make git curl python3-pip bc
#   # apt install gcc make git curl python3-pip bc
#   # python3 -m pip install --break-system-packages kconfiglib
set -e

HERE=$(cd "$(dirname "$0")" && pwd)
ROOT=$(cd "$HERE/.." && pwd)
BUILD=$ROOT/build
LINUX_TAG=v6.12
BUSYBOX_TAG=1_36_1
JOBS=$(nproc 2>/dev/null || echo 2)

log() { printf '\n\033[1;32m== %s\033[0m\n' "$*"; }

log "preparing build tools"
command -v gcc >/dev/null || { echo "gcc is required"; exit 1; }
command -v make >/dev/null || { echo "make is required"; exit 1; }
command -v git >/dev/null || { echo "git is required"; exit 1; }
command -v curl >/dev/null || { echo "curl is required"; exit 1; }
python3 -c 'import kconfiglib' 2>/dev/null || {
    log "installing kconfiglib"
    python3 -m pip install --break-system-packages kconfiglib
}
if ! command -v bc >/dev/null; then
    log "installing bc (the kernel needs it for include/generated/timeconst.h)"
    if ! sudo apt-get install -y bc >/dev/null 2>&1; then
        # Fallback: build GNU bc from source.  Only bc/bc is needed; the
        # documentation targets fail on machines without makeinfo, harmlessly.
        if [ ! -d "$BUILD/gnu-bc" ]; then
            git clone --depth 1 https://github.com/fivepiece/gnu-bc.git "$BUILD/gnu-bc"
        fi
        (cd "$BUILD/gnu-bc" && ./configure --quiet && make -k -j"$JOBS" >/dev/null 2>&1 || true)
        sudo cp "$BUILD/gnu-bc/bc/bc" /usr/local/bin/bc
    fi
fi

mkdir -p "$BUILD"
cd "$BUILD"

log "fetching Linux $LINUX_TAG"
if [ ! -d linux ]; then
    git clone --depth 1 --branch "$LINUX_TAG" --single-branch \
        https://github.com/torvalds/linux.git linux
fi
cd linux
if git apply --check "$HERE/patches/pocketos-kernel.patch" 2>/dev/null; then
    git apply "$HERE/patches/pocketos-kernel.patch"
fi
cd "$BUILD"

log "fetching BusyBox $BUSYBOX_TAG"
if [ ! -d busybox ]; then
    git clone --depth 1 --branch "$BUSYBOX_TAG" --single-branch \
        https://github.com/mirror/busybox.git busybox
fi

log "building static BusyBox"
cd busybox
if [ ! -f .config ]; then
    make defconfig >/dev/null
    sed -i 's/^# CONFIG_STATIC is not set$/CONFIG_STATIC=y/' .config
    # 'tc' (traffic control) does not build against newer kernel headers and
    # PocketOS does not need it.
    sed -i 's/^CONFIG_TC=y$/# CONFIG_TC is not set/' .config
    make oldconfig </dev/null >/dev/null
fi
make -j"$JOBS" >/dev/null
cd "$BUILD"

log "assembling the root filesystem"
rm -rf rootfs
mkdir -p rootfs
cp -a "$HERE/rootfs/." rootfs/
cd busybox
make install CONFIG_PREFIX="$BUILD/rootfs" >/dev/null
cd "$BUILD"
cd rootfs
mkdir -p dev proc sys tmp run var/log var/run var/tmp var/lock var/lib \
         var/spool mnt media opt srv root home/user lib lib/modules \
         usr/share/udhcpc
chmod +x init usr/bin/* usr/share/udhcpc/default.script
cd "$BUILD"

log "compiling the PocketOS extras"
for app in sysinfo snake life; do
    gcc -static -O2 -o rootfs/usr/bin/$app "$HERE/apps/$app.c"
done

log "packing the initramfs"
python3 "$HERE/mkcpio.py" rootfs rootfs.cpio.gz

log "generating the kernel configuration"
cd linux
srctree=. ARCH=x86 SRCARCH=x86 KERNELVERSION="$LINUX_TAG" CC=gcc LD=ld \
    python3 "$HERE/make_config.py"
touch .config
sleep 1
touch include/config/auto.conf include/config/auto.conf.cmd \
      include/generated/autoconf.h include/generated/rustc_cfg

log "building the kernel (this takes a while)"
# Use ccache for the kernel objects when it is installed (speeds up rebuilds).
if command -v ccache >/dev/null 2>&1; then
    make -j"$JOBS" CC="ccache gcc" HOSTCC="ccache gcc" bzImage
else
    make -j"$JOBS" bzImage
fi

log "done"
cp arch/x86/boot/bzImage "$ROOT/pocketos.efi"
cp arch/x86/boot/bzImage "$ROOT/BOOTX64.EFI"
ls -lh "$ROOT/pocketos.efi" "$ROOT/BOOTX64.EFI"
echo
echo "  PocketOS is ready: $ROOT/pocketos.efi"
echo "  Put it on an SD card:  sudo $ROOT/scripts/setup-sd-linux.sh /dev/mmcblk0"
echo
