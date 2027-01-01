# Status Report — Dell Inspiron 3531 / Linux Mint Rescue

_Report as supplied by the user on 2027-01-01. Preserved verbatim in substance._

## 1. Hardware

- Laptop: Dell Inspiron 3531
- CPU: Intel Pentium N3530 (64-bit, Bay Trail, 4 cores)
- RAM: 4 GB DDR3 (3.89 GB usable), 1 SODIMM slot
- GPU: Intel HD Graphics (Bay Trail)
- Storage: 500 GB 5400 RPM HDD — WDC WD5000LPVX-75V0TT0, healthy (Disk is OK)
- Wi-Fi: Qualcomm Atheros AR9485 (PCI 168c:0032), kernel module ath9k
- Battery: Dead — runs only on charger
- Boot mode: Legacy BIOS, Secure Boot OFF
- USB cable: Charge-only (no data transfer to phone)
- Phone: Android, not rooted; used with microSD card only

## 2. Boot Media (Current Limitation)

- Media: 64 GB microSD card inside a USB card reader
- ISO: Linux Mint 21.3 Xfce (64-bit)
- Flashing: Rufus 4.16 Portable, MBR, Large FAT32, DD mode
- Critical issue: The microSD card/reader is physically failing under load.
  - SQUASHFS error: Failed to read block / Unable to read page / xz decompression failed
  - modprobe ath9k: Input/output error
  - Segmentation fault on file copy
- Current workaround: Boot with `quiet splash nomodeset toram` — entire live
  system loads into RAM, allowing the desktop and terminal to run without
  further SD reads.

## 3. Why There Is No Rufus Now

- Windows was completely erased from the HDD during installation.
- The current environment is the Linux Mint live session (running from RAM via toram).
- Rufus is a Windows-only tool and cannot be used in this Linux environment.
- Without a second working computer or a healthy USB drive, flashing a new ISO
  is not currently possible.

## 4. Hard Drive Partition Layout (/dev/sda, GPT)

| Partition    | Size  | Type    | State                          |
|--------------|-------|---------|--------------------------------|
| /dev/sda1    | 1 MB  | BIOS Boot | present                      |
| /dev/sda2    | 538 MB| FAT (EFI) | empty (no /EFI)              |
| /dev/sda3    | 500 GB| Ext4    | Mounted at /mnt during repairs |
| Free space   | 1.1 MB| —       | —                              |

- /dev/sda3 was formatted with `mkfs.ext4 -F` at one point.
- Kernel and initrd exist: `vmlinuz-5.15.0-91-generic`,
  `initrd.img-5.15.0-91-generic`.
- But the system is incomplete: /mnt/usr/bin had only ~58 files,
  /mnt/lib/modules was empty after an interrupted copy.
- rsync from the RAM system to /mnt was interrupted by RAM exhaustion
  (system froze after ~1 hour).
- Final state before last boot: GRUB menu was visible on /dev/sda (entry Mint),
  but booting led to:
  - ACPI BIOS Error (harmless Dell firmware warnings)
  - `Kernel panic - not syncing: Attempted to kill init! exitcode=0x00000100`

## 5. GRUB Status

- `grub-install --boot-directory=/mnt/boot /dev/sda` succeeded:
  Installation finished. No error reported.
- /mnt/boot/grub/i386-pc/ modules were copied from the RAM system.
- /mnt/boot/grub/grub.cfg was manually written and verified:

```text
set timeout=5
set default=0
menuentry "Mint" {
insmod part_gpt
insmod ext2
set root=(hd0,gpt3)
linux /boot/vmlinuz-5.15.0-91-generic root=/dev/sda3 ro quiet splash nomodeset
initrd /boot/initrd.img-5.15.0-91-generic
}
```

- GRUB does load from HDD and passes control to the kernel, but the kernel
  panics because the root filesystem is incomplete.

## 6. Wi-Fi Status

- `nmcli device status`: only lo (loopback) shown.
- `sudo modprobe ath9k` → ERROR: could not insert 'ath9k': Input/output error.
- `dmesg | grep -i ath9k` → no output.
- Wi-Fi driver is corrupted in the current RAM copy because the failing SD
  card data was loaded into RAM by toram.
- Phone USB tethering is impossible (charge-only cable).
- Phone Bluetooth tethering is possible in theory but slow and needs pairing;
  not yet confirmed working.

## 7. What Has Failed

- Normal Mint 27 live boot (white/garbled screen).
- Mint 21.3 live install from SD card (SQUASHFS read errors; 4-hour hang at
  Creating ext4 file system).
- Repair from SD card without toram (Input/output errors, segfaults).
- chroot into HDD (missing /bin/bash on installed system).
- Interrupted rsync copy to HDD (RAM exhaustion → freeze → kernel panic on boot).
- Wi-Fi via ath9k in RAM session (corrupted module).

## 8. What Has Worked

- Booting Mint 21.3 live with `nomodeset` and `toram`.
- Formatting /dev/sda3 with mkfs.ext4.
- Installing GRUB to /dev/sda from the RAM session.
- Creating a valid grub.cfg and getting GRUB to start the kernel from the HDD.
- Confirming the 500 GB HDD itself is healthy.

## 9. Immediate Blocker

- No healthy boot medium. The microSD card is failing; Windows is gone so
  Rufus cannot be run locally; the phone cable is charge-only; the phone is
  not rooted.
- No internet on the laptop, because ath9k is corrupted in the RAM copy.
- The HDD system is incomplete, so it kernel-panics even though GRUB works.

## 10. Realistic Path Forward (No Rufus, No New USB Today)

1. Reboot SD card with `toram nomodeset` to get a working RAM session again.
2. Copy the live system to /dev/sda3 carefully, directory by directory with
   `cp -a` instead of rsync, to avoid RAM exhaustion:

   ```bash
   sudo mount /dev/sda3 /mnt
   sudo cp -a /bin /sbin /lib /lib64 /usr /etc /var /mnt/
   ```

   Wait after each command. Exclude /proc, /sys, /dev, /run, /tmp, /mnt,
   /media, /rofs, /cow.

3. Rebuild GRUB:

   ```bash
   sudo cp -r /usr/lib/grub/i386-pc /mnt/boot/grub/
   sudo grub-install --boot-directory=/mnt/boot /dev/sda
   ```

   Rewrite grub.cfg with the printf command already tested.

4. Power off, remove SD, boot HDD. If it boots to a desktop, the system is
   usable; then fix Wi-Fi using Bluetooth file transfer or a borrowed USB
   drive later.

5. If the copy fails again or the system still panics, a clean reinstall from
   a healthy USB drive (flashed on another computer with Rufus or Etcher) is
   the only reliable solution.

## 11. One-Line Summary

GRUB now works on the 500 GB HDD and the HDD is healthy, but the installed
Mint system on /dev/sda3 is incomplete because the microSD card is failing
and the rsync copy was interrupted by RAM exhaustion; there is no working
Rufus/Windows/USB today, so the only options are a careful
directory-by-directory cp -a copy from the toram RAM session or a clean
reinstall once a healthy USB drive is available.
