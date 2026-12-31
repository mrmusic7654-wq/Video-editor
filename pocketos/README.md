# PocketOS

**A complete little operating system that lives in one single file.**

`pocketos.efi` is a Linux kernel with a tiny userland (BusyBox + a few small
programs) baked into it. Copy that one file onto an SD card, boot the laptop
from it, and you have a working OS. Copy the same file to the laptop's hard
drive and you never need the card (or a USB stick) again.

```
pocketos/
  pocketos.efi          the OS (this is the file you copy around)
  BOOTX64.EFI           the same file, already named for the SD card
  scripts/              helpers that put the file on an SD card / hard drive
  build-system/         everything needed to rebuild the OS from source
```

---

## 1. What you need

* An x86-64 laptop with **UEFI** firmware (anything made after ~2012).
  Legacy BIOS (non-UEFI) laptops are not supported.
* **Secure Boot turned off** (the OS is not signed).  Look for
  *Secure Boot* in the firmware settings (F2 / Del at power-on) and set it to
  *Disabled*.
* An SD card (any size, FAT32) - or a USB stick if you prefer.

## 2. Boot it from an SD card

### Windows

1. Insert the SD card.
2. If it is not FAT32 already, format it: right-click the drive in Explorer →
   *Format* → *FAT32*.  (For cards larger than 32 GB Windows hides FAT32;
   use an admin Command Prompt: `format E: /FS:FAT32`.)
3. Open **PowerShell as Administrator** in this folder and run:

   ```powershell
   .\scripts\setup-sd-windows.ps1 -Drive E:
   ```

   (`-Drive E:` = the letter of your SD card.  Add `-Format` to format it
   from the script instead.)
4. Eject the card, put it in the laptop.
5. Power on and press **F12** (the boot menu).
6. Choose the entry for the card that starts with **UEFI:**.

### Linux

```sh
sudo ./scripts/setup-sd-linux.sh /dev/mmcblk0     # or /dev/sdb
```

Then F12 → **UEFI:** entry for the card.

## 3. Move it to the hard drive (no card needed afterwards)

### Windows (PowerShell as Administrator)

```powershell
.\scripts\setup-hdd-windows.ps1              # copy into the EFI partition
.\scripts\setup-hdd-windows.ps1 -BootEntry   # ... and add a "PocketOS" menu entry
```

### Linux

```sh
sudo ./scripts/setup-hdd-linux.sh
sudo ./scripts/setup-hdd-linux.sh --bootentry   # optional efibootmgr entry
```

After that, **F12 → "UEFI: \<your disk\>"** (or the *PocketOS* entry) boots
straight from the hard drive.  The SD card can stay in a drawer.

## 4. Using PocketOS

When it boots you get a shell (root, no password).  Type:

| Command | What it does |
|---|---|
| `pocket` | the PocketOS menu (system info, games, network, web server, ...) |
| `sysinfo` | kernel / CPU / memory summary |
| `help` | every command on the system (hundreds of BusyBox tools) |
| `snake`, `life` | two tiny terminal games |
| `netup` | bring up the network with DHCP |
| `vi`, `top`, `wget`, `httpd`, `nc`, `tar`, `gzip`, `fdisk`, ... | all there |

A few useful things:

```sh
mount /dev/mmcblk0p1 /mnt     # mount the SD card (to copy files to it)
netup                         # DHCP on the wired network
httpd -p 8080 -h /            # serve files over the network
lsblk                         # list disks
fdisk -l                      # partition table
```

PocketOS runs entirely in RAM (like a "live" Linux), so anything you change is
gone after a reboot.  To keep a file, copy it to the SD card or to another
disk you mount.

## 5. What is inside

* **Linux 6.12** (x86-64), built-in drivers for: NVMe/SATA/USB storage,
  ext4 / vfat / exfat / ntfs / iso9660 filesystems, wired Ethernet (e1000e,
  r8169, USB adapters), USB keyboard/mouse, PS/2 and I2C touchpads,
  EFI framebuffer console, ACPI.
* **BusyBox** (statically linked) - the shell and ~400 Unix tools.
* Three small C programs: `sysinfo`, `snake`, `life`.
* The whole thing is **one file** (`pocketos.efi`, see size below); the
  userland is an initramfs embedded in the kernel, so there is nothing else
  to install.

### Known limitations

* **No Wi-Fi**: the free drivers need proprietary firmware blobs that cannot
  be redistributed here.  Wired Ethernet and USB-Ethernet adapters work.
* **No persistence** out of the box (it is a live system in RAM).
* **UEFI only**, **Secure Boot off**.
* Very new CPUs/GPUs may need a newer kernel; 6.12 covers hardware up to
  ~2024.

## 6. License

The operating system contains GPL-2.0 software (the Linux kernel and
BusyBox); their source is available from kernel.org and busybox.net, and
this repository's `build-system/` shows how it was built.  The PocketOS
scripts and the three small programs are provided freely - do whatever you
like with them.

## 7. Rebuilding

See `build-system/README.md`.  Short version:

```sh
cd build-system
./build.sh          # downloads sources, builds busybox + kernel + pocketos.efi
```

The build needs: Linux, `gcc`, `make`, `python3` + `kconfiglib`, and `bc`.
