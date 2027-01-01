# Revised Rescue Plan — Dell Inspiron 3531 / Mint 21.3

Companion to [mint-rescue-status.md](mint-rescue-status.md). This corrects
Step 10 of the original report before it is attempted. **Do not run the
original one-shot `cp -a /bin /sbin /lib /lib64 /usr /etc /var /mnt/` command.**

## Diagnosis in one paragraph

GRUB is fine and the HDD is fine. The panic
`Attempted to kill init! exitcode=0x00000100` means the kernel started and
PID 1 (`/sbin/init` → systemd) exited with code 1 — almost certainly because
the copied root filesystem is missing binaries/libraries. The job is not
"fix GRUB" again; it is "get a *complete, verified* root filesystem onto
/dev/sda3, then regenerate fstab/initramfs/GRUB from inside it." The failing
microSD is the top risk: anything copied from a corrupt RAM image will be
corrupt on disk too.

## Critical corrections to the original Step 10

1. **Prefer the real installer over a manual copy.** Once booted with
   `toram`, the live system source is in RAM, not on the SD card. Running
   the normal Mint installer (Ubiquity) from that session streams files
   RAM → HDD and creates fstab, user, initramfs and GRUB correctly. The
   earlier 4-hour hang was without `toram`. Try the installer first;
   manual copy is only the fallback (Option B below).
2. **Mint 21.3 uses merged-usr.** `/bin`, `/lib`, `/lib64`, `/sbin` are
   symlinks into `/usr`. Copying them as data is wrong/confusing — copy
   `/usr` (and `/etc`, `/boot`, `/var`, `/opt`, `/srv`) and recreate the
   symlinks. Never copy them as separate trees.
3. **Add swap before copying.** With 4 GB RAM and a toram image already in
   RAM, page cache during a long copy can exhaust memory and freeze the
   machine (as already happened). A swapfile/partition on the HDD, plus
   `sync` + `drop_caches` between chunks, prevents that.
4. **Copy in small chunks, verify after each.** `cp -a /usr` in one go is
   the same failure mode as the interrupted rsync. Go sub-directory by
   sub-directory, `sync`, drop caches, check `dmesg` for I/O errors.
5. **Regenerate, don't hand-write:** after a manual copy, write fstab by
   UUID, then chroot and run `update-initramfs -u` and `update-grub`
   (bind-mounting /dev, /proc, /sys first). Hand-written grub.cfg is only
   a bootstrap aid — it already works, don't reinvest in it.
6. **Do not reboot until the checklist passes** (see Option B, step 8):
   `/mnt/sbin/init` exists and is executable, modules present, fstab
   matches `blkid`, update-grub found the kernel. Rebooting earlier is
   exactly how the kernel panic happened.
7. **Stay on Mint 21.3.** Mint 22 / Ubuntu 24.04 needs CPU features beyond
   the Bay Trail N3530 and will not boot reliably. Do not "upgrade" the ISO.

## First 10 minutes in the toram session (diagnostics before any copy)

Boot with kernel line `quiet splash nomodeset toram`, then run:

```bash
cat /proc/cmdline
free -h
lsblk -o NAME,SIZE,FSTYPE,UUID,MOUNTPOINT
sudo dmesg | grep -i -E "squashfs|xz|ath9k|I/O error" | tail -n 50
ls -l /lib/modules/$(uname -r)/kernel/drivers/net/wireless/ath/ath9k/
file /lib/modules/$(uname -r)/kernel/drivers/net/wireless/ath/ath9k/ath9k.ko*
modinfo ath9k; echo "modinfo exit: $?"
sudo modprobe ath9k; echo "modprobe exit: $?"
mount | grep -E "rofs|cow|casper|toram"
df -h
```

Interpretation:

- New SQUASHFS/xz errors during/after toram → the RAM image itself is
  corrupt. Retry the toram boot once (reseat card/reader first, cool-down
  helps a failing reader). If errors persist, *no* copy from this medium
  can be trusted — stop and go to "When to abandon" below.
- `modinfo ath9k` fails or the .ko file size looks wrong → that block is
  corrupt; expect the same corruption anywhere else in the image. The
  installer may still fail on that file — watch for it.
- Clean dmesg and `modprobe ath9k` succeeds → Wi-Fi may even work now;
  `nmcli device status` to check.

## Option A (preferred): Install from the toram session

1. Boot `nomodeset toram` as above, run the diagnostics.
2. Optional but recommended on 4 GB RAM: give the session swap space on the
   HDD first (the installer will repartition anyway):

   ```bash
   sudo mount /dev/sda3 /mnt
   sudo truncate -s 2G /mnt/swapfile && sudo chmod 600 /mnt/swapfile
   sudo mkswap /mnt/swapfile && sudo swapon /mnt/swapfile
   free -h   # swap should now show ~2G
   ```

   (If running the installer, it creates its own swapfile on the target;
   this pre-swap only protects the live session.)
3. Launch **Install Linux Mint** from the desktop/menu. Choose the guided
   "Erase disk" — /dev/sda3 contains only the incomplete install, there is
   no user data to preserve per the status report. Legacy BIOS mode is
   fine; the empty 538 MB FAT partition and 1 MB BIOS-boot partition will
   be recreated/used by the installer. Do not pick Mint 22.
4. Finish install, reboot *without* the SD card, confirm GRUB → Mint boots
   to the login screen. The harmless ACPI BIOS Error lines can be ignored.
5. Only then deal with Wi-Fi (below). A working offline install matters
   more than internet on day one.

If the installer itself hangs/errors with I/O errors reading the source,
the RAM image is corrupt — fall through to Option B only if diagnostics
were clean; otherwise stop (see "When to abandon").

## Option B (fallback): Manual copy, done safely

Only if Ubiquity fails but the toram image passed diagnostics.

```bash
# 0. Start clean and create swap FIRST (RAM-exhaustion protection)
sudo umount /mnt 2>/dev/null
sudo mkfs.ext4 -F /dev/sda3
sudo mount /dev/sda3 /mnt
sudo truncate -s 2G /mnt/swapfile && sudo chmod 600 /mnt/swapfile
sudo mkswap /mnt/swapfile && sudo swapon /mnt/swapfile

# 1. Empty skeleton (do NOT copy live /proc /sys /dev /run /tmp /mnt /media)
sudo mkdir -p /mnt/{usr,etc,boot,var,opt,srv,home,root,tmp,mnt,media,proc,sys,dev,run}
sudo chmod 1777 /mnt/tmp

# 2. Copy /usr in chunks, syncing and clearing cache between each chunk.
#    Repeat the pattern for subdirectories: bin lib libexec sbin share src include
for d in bin lib libexec sbin share; do
  sudo cp -a /usr/$d /mnt/usr/ && sync
  sudo sh -c 'echo 3 > /proc/sys/vm/drop_caches'
  sudo dmesg | grep -i -E "I/O error|squashfs" | tail -n 5
done

# 3. Smaller trees, same chunk-and-sync pattern
sudo cp -a /etc /mnt/ && sync
sudo cp -a /boot/. /mnt/boot/ && sync
sudo cp -a /var/lib /mnt/var/ && sync     # skip huge /var/cache if short on space/time
sudo cp -a /opt /srv /mnt/ 2>/dev/null; sync

# 4. Recreate merged-usr symlinks (pointing into /usr)
cd /mnt && sudo ln -sfn usr/bin bin && sudo ln -sfn usr/sbin sbin \
  && sudo ln -sfn usr/lib lib && sudo ln -sfn usr/lib64 lib64

# 5. fstab by UUID (the live system's fstab points at the SD/live media)
sudo blkid /dev/sda3        # note the UUID
printf 'UUID=<UUID-OF-sda3> / ext4 defaults 0 1\n/swapfile none swap sw 0 0\n' \
  | sudo tee /mnt/etc/fstab

# 6. Chroot and regenerate initramfs + GRUB config properly
sudo mount --bind /dev /mnt/dev
sudo mount --bind /proc /mnt/proc
sudo mount --bind /sys /mnt/sys
sudo cp -L /etc/resolv.conf /mnt/etc/resolv.conf
sudo chroot /mnt update-initramfs -u -k $(ls /mnt/lib/modules | head -n1)
sudo chroot /mnt update-grub        # must report finding /boot/vmlinuz-5.15.0-91-generic
sudo grub-install --target=i386-pc --boot-directory=/mnt/boot /dev/sda
sudo umount -R /mnt
```

### 8. Pre-reboot checklist — ALL must pass, otherwise do not reboot

```bash
sudo mount /dev/sda3 /mnt
test -x /mnt/sbin/init && echo "init OK" || echo "INIT MISSING - STOP"
ls /mnt/usr/lib/systemd/systemd
ls /mnt/lib/modules/
ls /mnt/boot/vmlinuz-* /mnt/boot/initrd.img-*
cat /mnt/etc/fstab
grep -E "vmlinuz|initrd" /mnt/boot/grub/grub.cfg
sudo umount /mnt && sync
```

Only then: power off, remove SD card, boot from HDD.

## Wi-Fi (ath9k) after a successful install

- First try the normal path: `rfkill unblock all`, `nmcli device status`,
  NetworkManager should see wlan0 if the installed ath9k.ko is intact.
- If the module is corrupt in the installed copy too, use the phone as a
  file ferry (small files survive the flaky reader better than an ISO):
  on the phone, download the Ubuntu 22.04 package
  `linux-modules-<kernel-version>-generic` (matching `uname -r`, e.g.
  5.15.0-91) from archive.ubuntu.com to the microSD via the phone, insert
  the card in the laptop reader, mount it, then either
  `sudo dpkg -i /media/mint/*/linux-modules-*.deb` or extract just
  `ath9k.ko*` from `lib/modules/.../kernel/drivers/net/wireless/ath/ath9k/`
  into the matching path on the laptop and `sudo modprobe ath9k`.
- Bluetooth tethering from the phone is a last resort (slow, fiddly
  pairing); the file-ferry method above is more reliable.

## When to abandon this medium

Stop and get a healthy USB stick flashed on any other computer
(Rufus/Etcher/balenaEtcher, DD mode, Mint 21.3 Xfce 64-bit — or Lubuntu
22.04 if a lighter system is preferred for the N3530/4 GB) if any of:

- SQUASHFS/xz errors appear during a `toram` load (RAM image corrupt).
- Repeated segfaults or I/O errors during the installer/copy.
- Diagnostics show corrupt module files beyond ath9k.

No amount of careful copying fixes corrupt source data. A healthy 8 GB+
USB stick is the reliable endgame; everything above is a same-day
workaround while none is available.

## Hardware notes

- Dead battery: always work on the charger; do not copy/install on
  battery-power loss risk.
- Try a different USB port for the reader (rear/direct ports, no hub),
  reseat and clean the microSD contacts, and let the reader cool between
  attempts — failing readers often work briefly when cool.
- 5400 RPM HDD is slow: installs/copies legitimately take tens of
  minutes. A hang with no disk activity + dmesg I/O errors is a failure;
  steady disk activity is normal.
</content>
