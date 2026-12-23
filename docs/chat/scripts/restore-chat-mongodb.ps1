<#
.SYNOPSIS
    Restores the Growth Lab Chat MongoDB database from a gzipped mongodump archive via mongorestore.
.DESCRIPTION
    Reads the target connection URI from -MongoUri or the GO_MONGO_URI environment variable.
    By default restores only chat collections (--nsInclude="*.chat_*") to avoid touching unrelated collections.
    Pass -Drop to drop existing target collections before restoring (use with caution).
.EXAMPLE
    $env:GO_MONGO_URI = "mongodb://localhost:27017/growth_lab_chat"
    .\docs\chat\scripts\restore-chat-mongodb.ps1 -ArchivePath ".\backups\chat\chat-mongodb-20261207-070000Z.archive.gz" -Drop
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [string]$ArchivePath,
    [string]$MongoUri = $env:GO_MONGO_URI,
    [string]$NamespaceInclude = "*.chat_*",
    [switch]$Drop,
    [switch]$DryRun
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

if ([string]::IsNullOrWhiteSpace($MongoUri)) {
    throw "Missing MongoDB URI. Set GO_MONGO_URI environment variable or pass -MongoUri."
}

if (-not (Test-Path -LiteralPath $ArchivePath)) {
    throw "Backup archive not found: $ArchivePath"
}

if (-not $DryRun -and -not (Get-Command "mongorestore" -ErrorAction SilentlyContinue)) {
    throw "mongorestore was not found in PATH. Install MongoDB Database Tools first."
}

$resolvedArchive = (Resolve-Path -LiteralPath $ArchivePath).Path
$argsList = @(
    "--uri=$MongoUri",
    "--archive=$resolvedArchive",
    "--gzip",
    "--nsInclude=$NamespaceInclude"
)
if ($Drop) {
    $argsList += "--drop"
}

if ($DryRun) {
    $dropFlag = if ($Drop) { " --drop" } else { "" }
    Write-Host "[DryRun] Source archive: $resolvedArchive"
    Write-Host "[DryRun] Command: mongorestore --uri=<GO_MONGO_URI> --archive=""$resolvedArchive"" --gzip --nsInclude=""$NamespaceInclude""$dropFlag"
    exit 0
}

Write-Host "Starting Chat MongoDB restore from: $resolvedArchive (nsInclude=$NamespaceInclude, drop=$Drop)"
& mongorestore @argsList
if ($LASTEXITCODE -ne 0) {
    throw "mongorestore failed with exit code $LASTEXITCODE."
}

Write-Host "Restore completed successfully."
