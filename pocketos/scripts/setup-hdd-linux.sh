#!/bin/sh
# PocketOS - install the OS on the laptop's own HDD (Linux)
#
#   ./setup-hdd-linux.sh              # copy into the EFI System Partition
#   ./setup-hdd-linux.sh --bootentry  # also add an efibootmgr entry
set -e

HERE=$(cd "$(dirname "$0")/.." && pwd)
SRC="$HERE/BOOTX64.EFI"
[ -f "$SRC" ] || { echo "cannot find $SRC"; exit 1; }

# Find the EFI System Partition (a small FAT filesystem).
ESP=""
for p in $(lsblk -nr -o NAME,PARTTYPENAME | awk '/EFI System/{print "/dev/" $1}'); do
    ESP="$p"
done
if [ -z "$ESP" ]; then
    for p in $(lsblk -nr -o NAME,FSTYPE | awk '/vfat/{print "/dev/" $1}'); do
        ESP="$p"
        break
    done
fi
[ -n "$ESP" ] || { echo "could not find the EFI System Partition"; exit 1; }

echo "EFI System Partition: $ESP"
MNT=$(mktemp -d)
trap 'umount "$MNT" 2>/dev/null; rmdir "$MNT" 2>/dev/null' EXIT
mount "$ESP" "$MNT"

mkdir -p "$MNT/EFI/PocketOS" "$MNT/EFI/BOOT"
cp "$SRC" "$MNT/EFI/PocketOS/BOOTX64.EFI"
cp "$SRC" "$MNT/EFI/BOOT/BOOTX64.EFI"
sync

if [ "$1" = "--bootentry" ] && command -v efibootmgr >/dev/null 2>&1; then
    efibootmgr --create --disk "$ESP" --label "PocketOS" \
        --loader '\EFI\PocketOS\BOOTX64.EFI' || true
fi

echo ""
echo "  PocketOS is installed on the HDD."
echo "  Press F12 at power-on and choose 'UEFI: <your disk>' or 'PocketOS'."
echo ""
