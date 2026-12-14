$ErrorActionPreference = "Stop"
Get-Command adb, codex | Out-Null
$port = "tcp:47891"
$env:CODEX_HOME = Join-Path $env:LOCALAPPDATA "MD3-Codex-Test"
New-Item -ItemType Directory -Force -Path $env:CODEX_HOME | Out-Null
Remove-Item Env:OPENAI_API_KEY, Env:CODEX_API_KEY -ErrorAction SilentlyContinue
$bytes = New-Object byte[] 16
$rng = [Security.Cryptography.RandomNumberGenerator]::Create()
$rng.GetBytes($bytes)
$rng.Dispose()
$key = [BitConverter]::ToString($bytes).Replace("-", "").ToLowerInvariant()
$hash = [Security.Cryptography.SHA256]::Create()
$digest = [BitConverter]::ToString($hash.ComputeHash([Text.Encoding]::ASCII.GetBytes($key))).Replace("-", "").ToLowerInvariant()
$hash.Dispose()
$folder = New-Item -ItemType Directory -Path (Join-Path $env:TEMP ([guid]::NewGuid().ToString()))
Push-Location $folder.FullName
try {
    adb reverse --no-rebind $port $port
    if ($LASTEXITCODE -ne 0) { throw "Check adb devices and port 47891" }
    try {
        Write-Host "MD3 USB password (private, valid for this session): $key"
        Write-Host "Press Ctrl+C after the test."
        codex app-server --listen ws://127.0.0.1:47891 --ws-auth capability-token --ws-token-sha256 $digest
    } finally { adb reverse --remove $port }
} finally {
    Pop-Location
    if (!(Get-ChildItem -Force $folder.FullName)) { Remove-Item $folder.FullName }
}
