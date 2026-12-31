#!/usr/bin/env python3
"""Generate PocketOS kernel configuration without the C kconfig tools.

We parse the kernel Kconfig tree with kconfiglib (pure Python), start from the
x86_64 defconfig fragment, apply PocketOS-specific settings, and emit:
  .config                                  - kernel config
  include/generated/autoconf.h             - C header (kconfiglib format)
  include/config/auto.conf                 - make include used by Kbuild
  include/config/auto.conf.cmd             - empty (no Kconfig env deps)
  include/generated/rustc_cfg              - empty (no Rust)

The C kconfig programs (scripts/kconfig/conf) are not needed and are not run.
"""
import os
import sys

import kconfiglib

HERE = os.path.dirname(os.path.abspath(__file__))
# The build tree (kernel sources, rootfs.cpio.gz) lives in ../build by default.
BUILD = os.path.abspath(os.environ.get("POCKETOS_BUILD", os.path.join(HERE, "..", "build")))
LINUX = os.path.join(BUILD, "linux")
ROOTFS_CPIO = os.path.join(BUILD, "rootfs.cpio.gz")

os.chdir(LINUX)

k = kconfiglib.Kconfig("Kconfig", warn=False)

# Start from the architecture defconfig fragment; kconfiglib fills in the
# Kconfig defaults for everything the fragment does not mention.
k.load_config("arch/x86/configs/x86_64_defconfig", replace=True)

warnings = []


def sym(name):
    s = k.syms.get(name)
    if s is None:
        warnings.append("symbol not found: " + name)
    return s


def y(name):
    s = sym(name)
    if s is not None and not s.set_value(2):
        warnings.append("cannot set %s=y" % name)


def n(name):
    s = sym(name)
    if s is not None and not s.set_value(0):
        warnings.append("cannot set %s=n" % name)


def s(name, value):
    s_ = sym(name)
    if s_ is not None and not s_.set_value(value):
        warnings.append("cannot set %s=%r" % (name, value))


# ---------------------------------------------------------------- core -----
n("MODULES")                       # everything is built into one file
y("EFI")
y("EFI_STUB")                      # lets UEFI firmware boot the file directly
y("BLK_DEV_INITRD")
y("RD_GZIP")
s("INITRAMFS_SOURCE", ROOTFS_CPIO)
y("INITRAMFS_COMPRESSION_GZIP")
y("CMDLINE_BOOL")
s("CMDLINE", "earlyprintk=serial,ttyS0,115200 console=ttyS0,115200 console=tty0 loglevel=7 ignore_loglevel")
y("DEVTMPFS")
y("DEVTMPFS_MOUNT")
y("TMPFS")
y("PROC_FS")
y("SYSFS")
y("UNIX")
y("INET")
y("PACKET")
y("NET")
y("BINFMT_ELF")
y("BINFMT_SCRIPT")
y("UNIX98_PTYS")
y("INOTIFY_USER")
y("EPOLL")
y("SIGNALFD")
y("TIMERFD")
y("PRINTK")
y("MAGIC_SYSRQ")
y("ACPI")
y("ACPI_BUTTON")
y("SMP")
s("NR_CPUS", "32")
y("HZ_1000")

# ------------------------------------------------------------- storage -----
y("BLK_DEV_SD")
y("SCSI")
y("SATA_AHCI")
y("ATA")
y("NVME_CORE")
y("BLK_DEV_NVME")
y("MMC")
y("MMC_BLOCK")
y("MMC_SDHCI")
y("MMC_SDHCI_PCI")
y("MMC_SDHCI_ACPI")
y("MMC_SDHCI_PLTFM")
y("EFI_PARTITION")
y("MSDOS_PARTITION")
y("BLK_DEV_LOOP")

# ----------------------------------------------------------------- USB -----
y("USB")
y("USB_STORAGE")
y("USB_XHCI_HCD")
y("USB_EHCI_HCD")
y("USB_OHCI_HCD")
y("USB_UHCI_HCD")
y("USB_USBNET")
y("USB_RTL8152")
y("USB_AX88179_178A")
y("USB_NET_CDCETHER")
y("USB_NET_CDC_NCM")
y("USB_NET_SMSC95XX")
y("USB_NET_LAN78XX")
y("USB_SERIAL")
y("USB_SERIAL_FTDI_SIO")
y("USB_SERIAL_CP210X")
y("USB_SERIAL_CH341")
y("USB_SERIAL_PL2303")

# ---------------------------------------------------------------- input ----
y("INPUT")
y("INPUT_KEYBOARD")
y("KEYBOARD_ATKBD")
y("SERIO")
y("SERIO_I8042")
y("INPUT_EVDEV")
y("INPUT_MOUSE")
y("MOUSE_PS2")
y("MOUSE_PS2_SYNAPTICS")
y("MOUSE_PS2_TRACKPOINT")
y("MOUSE_PS2_ALPS")
y("HID")
y("HID_GENERIC")
y("HIDRAW")
y("USB_HID")
y("I2C_HID")
y("I2C_HID_ACPI")

# --------------------------------------------------------------- display ----
y("VT")
y("TTY")
y("FB")
y("FB_EFI")
y("FRAMEBUFFER_CONSOLE")
y("FONTS")
y("FONT_8x16")
y("VGA_CONSOLE")

# ----------------------------------------------------------------- net -----
y("E1000")
y("E1000E")
y("R8169")
y("IPV6")
# Wi-Fi is left out (the free drivers need redistributable firmware blobs);
# the cfg80211 regdb signature code would pull in the openssl-dependent
# certificate machinery.
n("WIRELESS")
n("CFG80211")
n("MAC80211")
n("RFKILL")

# ----------------------------------------------------------- filesystems ----
y("EXT4_FS")
y("VFAT_FS")
y("MSDOS_FS")
y("EXFAT_FS")
y("NTFS_FS")
y("ISO9660_FS")
y("JOLIET")
y("ZISOFS")
y("UDF_FS")
y("AUTOFS_FS")
y("NLS")
y("NLS_CODEPAGE_437")
y("NLS_ISO8859_1")
y("NLS_UTF8")
y("NLS_ASCII")

# ------------------------------------------------------------- trimming -----
n("WERROR")                        # never make warnings fatal
n("DEBUG_KERNEL")
n("BLK_DEV_IO_TRACE")
n("DEBUG_DEVRES")
n("EARLY_PRINTK_DBGP")
n("DEBUG_BOOT_PARAMS")
n("DEBUG_ENTRY")
n("PROVIDE_OHCI1394_DMA_INIT")
n("SCHEDSTATS")
n("SYSTEM_TRUSTED_KEYRING")        # would need openssl headers (extract-cert)
n("SYSTEM_DATA_VERIFICATION")      # selects SYSTEM_TRUSTED_KEYRING
n("KEXEC_BZIMAGE_VERIFY_SIG")      # also selects SYSTEM_TRUSTED_KEYRING
# Zeroing all of RAM on every allocation/free makes boot very slow on a
# 4 GB machine (and in emulators); the kernel does not need it for PocketOS.
n("INIT_ON_ALLOC_DEFAULT_ON")
n("INIT_ON_FREE_DEFAULT_ON")
# Static-key (jump label) patching needs objtool's site checks, which are
# disabled in this build (no libelf); the plain-branch fallback is correct.
n("JUMP_LABEL")

# objtool needs libelf, which is not available here.  The build-time
# objtool passes (ORC table, retpoline/IBT validation, static calls) are
# optional, so use the frame-pointer unwinder instead and skip objtool.
n("UNWINDER_ORC")
y("UNWINDER_FRAME_POINTER")

# ------------------------------------------------------------- writing ------
os.makedirs("include/config", exist_ok=True)
os.makedirs("include/generated", exist_ok=True)

k.write_config(".config")
k.write_autoconf("include/generated/autoconf.h")

# include/config/auto.conf: make-syntax mirror of .config (enabled symbols)
lines = []
with open(".config") as f:
    for line in f:
        line = line.rstrip("\n")
        if not line or line.startswith("#"):
            continue
        name, _, val = line.partition("=")
        if not _:
            continue
        if val.startswith('"') and val.endswith('"'):
            val = val[1:-1]
        lines.append("%s=%s" % (name, val))
with open("include/config/auto.conf", "w") as f:
    f.write("\n".join(lines) + "\n")

# Empty placeholder files: make only checks that they exist / are up to date.
open("include/config/auto.conf.cmd", "w").close()
open("include/generated/rustc_cfg", "w").close()

for w in warnings:
    print("WARN:", w, file=sys.stderr)

print("config written: .config, include/generated/autoconf.h, "
      "include/config/auto.conf")
print("MODULES=%s EFI_STUB=%s NVME=%s MMC=%s FB_EFI=%s FRAMEBUFFER_CONSOLE=%s"
      % (k.syms["MODULES"].tri_value, k.syms["EFI_STUB"].tri_value,
         k.syms["BLK_DEV_NVME"].tri_value, k.syms["MMC"].tri_value,
         k.syms["FB_EFI"].tri_value,
         k.syms["FRAMEBUFFER_CONSOLE"].tri_value))
