# PocketOS build system

Everything needed to rebuild `../pocketos.efi` from source.

```
build-system/
  build.sh                  one-shot build (fetches sources, builds everything)
  make_config.py            generates the kernel .config with kconfiglib
  mkcpio.py                 packs the root filesystem into a gzip cpio archive
  patches/pocketos-kernel.patch   the only kernel changes (see below)
  rootfs/                   the initramfs skeleton (init, /etc, menu scripts)
  apps/                     sysinfo.c, snake.c, life.c
```

Run it:

```sh
./build.sh
```

Requirements (Debian/Ubuntu):

```sh
apt install gcc make git curl python3-pip bc
python3 -m pip install --break-system-packages kconfiglib
```

The script downloads Linux v6.12 and BusyBox 1.36.1 itself.  If `bc` is
missing it builds GNU bc from source as well.

## How the single file is put together

1. **Kernel configuration** (`make_config.py`): the Kconfig tree is parsed
   with `kconfiglib` (pure Python) instead of the kernel's C `conf` tool, so
   no bison/flex/m4 are needed.  It starts from
   `arch/x86/configs/x86_64_defconfig`, turns module support off (everything
   is built in), enables the drivers PocketOS needs, and writes
   `.config`, `include/generated/autoconf.h` and `include/config/auto.conf`.

2. **Root filesystem** (`rootfs/` + BusyBox): BusyBox is built static and
   installed into `build/rootfs`; the PocketOS extras (`init`, `/etc`, the
   `pocket` menu, `sysinfo`, `snake`, `life`) are added, and `mkcpio.py`
   packs it all into `rootfs.cpio.gz`.

3. **Kernel**: `CONFIG_INITRAMFS_SOURCE` points at that cpio file, so the
   userland is embedded in the kernel image.  `arch/x86/boot/bzImage` is then
   a single file that UEFI firmware can boot directly (the kernel has an EFI
   stub).  It is copied to `../pocketos.efi` and `../BOOTX64.EFI`.

## Kernel patches (`patches/pocketos-kernel.patch`)

* `kernel/module/Kconfig`: `modules` → `option modules` (the shorthand is
  not understood by kconfiglib; the meaning is identical).
* `Makefile` / `scripts/Makefile.lib`: do not build or run `tools/objtool`.
  objtool needs libelf, which is not needed for a kernel that uses the
  frame-pointer unwinder, and every objtool pass (ORC table, retpoline/IBT
  validation, static calls) is optional.

The config also leaves out Wi-Fi (the free drivers need redistributable
firmware) and the certificate/keyring machinery (it needs OpenSSL headers),
which keeps the build free of extra host dependencies.
