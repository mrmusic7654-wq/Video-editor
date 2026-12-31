#!/bin/sh
# PocketOS - put the OS file on a FAT32 SD card (Linux)
#
#   ./setup-sd-linux.sh /dev/mmcblk0        # formats partition 1 (asks first)
#   ./setup-sd-linux.sh /dev/sdb1           # use an existing partition
#
# Then put the card in the laptop, press F12 at power-on and choose the
# SD card / "UEFI: ..." entry.
set -e

HERE=$(cd "$(dirname "$0")/.." && pwd)
SRC="$HERE/BOOTX64.EFI"
[ -f "$SRC" ] || { echo "cannot find $SRC"; exit 1; }

DEV=${1:?usage: $0 <sd-device-or-partition>}

case "$DEV" in
    */*[0-9]|[0-9]) PART=$DEV ;;
    *) PART="${DEV}p1" ;;
esac

echo "SD card device : $DEV"
echo "partition      : $PART"
if [ ! -e "$PART" ]; then
    echo "ERROR: $PART does not exist. Check the device name with: lsblk"
    exit 1
fi

echo "WARNING: this ERASES $PART"
printf "Type YES to continue: "
read -r ans
[ "$ans" = "YES" ] || exit 1

MNT=$(mktemp -d)
trap 'umount "$MNT" 2>/dev/null; rmdir "$MNT" 2>/dev/null' EXIT

mkfs.vfat -F 32 -n POCKETOS "$PART"
mount "$PART" "$MNT"
mkdir -p "$MNT/EFI/BOOT"
cp "$SRC" "$MNT/EFI/BOOT/BOOTX64.EFI"
sync
echo ""
echo "  PocketOS is on the SD card."
echo "  Eject it, put it in the laptop, press F12 and pick the 'UEFI:' SD entry."
echo ""
