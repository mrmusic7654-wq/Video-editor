# PocketOS - install the OS on the laptop's own HDD (Windows)
#
# Copies PocketOS into the EFI System Partition and (optionally) adds a
# "PocketOS" entry to the Windows boot menu, so the laptop boots it straight
# from the HDD - no USB stick, no SD card needed afterwards.
#
#   .\setup-hdd-windows.ps1              # copy only
#   .\setup-hdd-windows.ps1 -BootEntry   # also add a boot-menu entry

#Requires -RunAsAdministrator
param(
    [switch]$BootEntry
)
$ErrorActionPreference = 'Stop'

$here = Split-Path -Parent $PSScriptRoot
$src  = Join-Path $here 'BOOTX64.EFI'
if (-not (Test-Path $src)) { throw "cannot find $src" }

$letter = 'S'
$root = "$letter`:"

Write-Host "Mounting the EFI System Partition at $root ..."
mountvol "$root\" /S | Out-Null
if (-not (Test-Path "$root\EFI")) {
    mountvol "$root\" /D | Out-Null
    throw "could not mount the EFI System Partition (is S: free?)"
}

$dest = "$root\EFI\PocketOS"
New-Item -ItemType Directory -Force -Path $dest | Out-Null
Copy-Item $src (Join-Path $dest 'BOOTX64.EFI') -Force

# Also drop a copy at the firmware default path, so the F12 boot menu can
# always find it as a plain "UEFI: <disk>" entry.
New-Item -ItemType Directory -Force -Path "$root\EFI\BOOT" | Out-Null
Copy-Item $src (Join-Path $root 'EFI\BOOT\BOOTX64.EFI') -Force

if ($BootEntry) {
    Write-Host "Creating a boot menu entry ..."
    $out  = bcdedit /create /d "PocketOS" /application BOOTAPP
    $guid = ([regex]'\{[0-9a-fA-F-]+\}').Match(($out -join ' ')).Value
    if (-not $guid) { Write-Host "  could not parse bcdedit output; skipping entry" }
    else {
        bcdedit /set "$guid" device "partition=$root\" | Out-Null
        bcdedit /set "$guid" path   '\EFI\PocketOS\BOOTX64.EFI' | Out-Null
        bcdedit /set "$guid" description "PocketOS" | Out-Null
        Write-Host "  entry $guid created."
    }
}

mountvol "$root\" /D | Out-Null

Write-Host ""
Write-Host "  PocketOS is installed on the HDD." -ForegroundColor Green
Write-Host "  Press F12 at power-on and choose 'UEFI: <your disk>' or 'PocketOS'."
Write-Host ""
