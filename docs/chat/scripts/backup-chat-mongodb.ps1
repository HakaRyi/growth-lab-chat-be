<#
.SYNOPSIS
    Backs up the Growth Lab Chat MongoDB database to a timestamped gzipped archive via mongodump.
.DESCRIPTION
    Reads the connection URI from -MongoUri or the GO_MONGO_URI environment variable (never hardcoded)
    and writes a compressed archive (.archive.gz) under -OutputDir.
.EXAMPLE
    $env:GO_MONGO_URI = "mongodb://localhost:27017/growth_lab_chat"
    .\docs\chat\scripts\backup-chat-mongodb.ps1 -OutputDir ".\backups\chat"
#>
[CmdletBinding()]
param(
    [string]$MongoUri = $env:GO_MONGO_URI,
    [string]$OutputDir = (Join-Path (Get-Location) "backups\chat-mongodb"),
    [switch]$DryRun
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

if ([string]::IsNullOrWhiteSpace($MongoUri)) {
    throw "Missing MongoDB URI. Set GO_MONGO_URI environment variable or pass -MongoUri."
}

if (-not $DryRun -and -not (Get-Command "mongodump" -ErrorAction SilentlyContinue)) {
    throw "mongodump was not found in PATH. Install MongoDB Database Tools first."
}

$timestamp = (Get-Date).ToUniversalTime().ToString("yyyyMMdd-HHmmssZ")
$archiveFile = Join-Path $OutputDir ("chat-mongodb-" + $timestamp + ".archive.gz")

if ($DryRun) {
    Write-Host "[DryRun] Output archive: $archiveFile"
    Write-Host "[DryRun] Command: mongodump --uri=<GO_MONGO_URI> --archive=""$archiveFile"" --gzip"
    exit 0
}

if (-not (Test-Path -LiteralPath $OutputDir)) {
    New-Item -ItemType Directory -Path $OutputDir -Force | Out-Null
}

Write-Host "Starting Chat MongoDB backup to: $archiveFile"
& mongodump "--uri=$MongoUri" "--archive=$archiveFile" "--gzip"
if ($LASTEXITCODE -ne 0) {
    throw "mongodump failed with exit code $LASTEXITCODE."
}

$fileInfo = Get-Item -LiteralPath $archiveFile
Write-Host ("Backup completed successfully: {0} ({1:N0} bytes)" -f $fileInfo.FullName, $fileInfo.Length)
