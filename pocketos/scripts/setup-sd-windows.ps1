# PocketOS - put the OS file on a FAT32 SD card (Windows)
#
#   1. Insert the SD card.
#   2. Open PowerShell as Administrator.
#   3. Run:  .\setup-sd-windows.ps1 -Drive E:
#      (add -Format if the card is not already FAT32 - WARNING: erases the card)
#
# Then put the card in the laptop, press F12 at power-on and choose the
# SD card / "UEFI: ..." entry.

#Requires -RunAsAdministrator
param(
    [Parameter(Mandatory = $true)] [string]$Drive,
    [switch]$Format
)
$ErrorActionPreference = 'Stop'

$here = Split-Path -Parent $PSScriptRoot          # the pocketos folder
$src  = Join-Path $here 'BOOTX64.EFI'
if (-not (Test-Path $src)) { throw "cannot find $src" }

$letter = ($Drive -replace '[^a-zA-Z]', '')
if ($letter.Length -ne 1) { throw 'Drive must be one letter, for example  E:' }
$root  = $letter + ':\'

if ($Format) {
    Write-Host "WARNING: this ERASES every file on $root"
    if ((Read-Host "Type YES to continue") -ne 'YES') { exit 1 }
    format "$letter`:" /FS:FAT32 /Q /V:POCKETOS | Out-Null
}

if (-not (Test-Path $root)) { throw "$root is not present - insert the SD card first" }

$fs = (Get-Volume -DriveLetter $letter).FileSystem
if ($fs -ne 'FAT32') {
    throw "$root is $fs. PocketOS must live on a FAT32 partition. Re-run with -Format."
}

$dest = Join-Path $root 'EFI\BOOT'
New-Item -ItemType Directory -Force -Path $dest | Out-Null
Copy-Item $src (Join-Path $dest 'BOOTX64.EFI') -Force

Write-Host ""
Write-Host "  PocketOS is on the SD card." -ForegroundColor Green
Write-Host "  1. Safely eject the card, put it in the laptop."
Write-Host "  2. Power on and press F12 (boot menu)."
Write-Host "  3. Pick the SD card entry that starts with 'UEFI:'."
Write-Host ""
