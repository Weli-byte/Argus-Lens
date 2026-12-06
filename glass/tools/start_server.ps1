# Argus Glass sunucularını başlatır ve Tailscale ile (yalnızca kendi tailnet'inize) HTTPS olarak yayınlar.
#   powershell -ExecutionPolicy Bypass -File glass\tools\start_server.ps1
# Sunucular yalnızca 127.0.0.1'i dinler: ev ağından erişilemez, yalnızca Tailscale üzerinden erişilir.
#   Argus sunucusu (görü, konuşma, kişisel bellek): https://<makine>.<tailnet>.ts.net/
#   Relay + gözlük simülasyonu:                     https://<makine>.<tailnet>.ts.net:8443/
# Gerekli ortam değişkenleri: GEMINI_API_KEY (kullanıcı ortamında). İsteğe bağlı: GLASS_STT_MODEL, GLASS_LOCAL_MODEL.
$ErrorActionPreference = "Stop"
$glass = Split-Path -Parent $PSScriptRoot
$repo = Split-Path -Parent $glass
$logs = Join-Path $glass "server\data\logs"
New-Item -ItemType Directory -Force $logs | Out-Null

if (-not $env:GLASS_STT_MODEL) {
    $local = Join-Path $env:USERPROFILE ".cache\glass\whisper-large-v3-turbo"
    if (Test-Path (Join-Path $local "model.safetensors")) { $env:GLASS_STT_MODEL = $local }
}
if (-not $env:GLASS_LOCAL_MODEL) { $env:GLASS_LOCAL_MODEL = "gemma4:e2b" }  # S4 ölçümü: docs/S4_RAPOR.md
$env:GLASS_LENS_HOST = "127.0.0.1"
$env:GLASS_LENS_PORT = "8095"

function Stop-Port($port) {
    Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue |
        ForEach-Object { Stop-Process -Id $_.OwningProcess -Force -ErrorAction SilentlyContinue }
}
Stop-Port 8095; Stop-Port 8765

Start-Process -WindowStyle Hidden -WorkingDirectory $repo -FilePath "py" -ArgumentList "-3.14", "-m", "glass.server.glasses_api" `
    -RedirectStandardOutput (Join-Path $logs "lens.out.log") -RedirectStandardError (Join-Path $logs "lens.err.log")
$relayPy = Join-Path $glass "relay\.venv\Scripts\python.exe"
Start-Process -WindowStyle Hidden -WorkingDirectory (Join-Path $glass "relay") -FilePath $relayPy `
    -ArgumentList "-m", "uvicorn", "relay:app", "--host", "127.0.0.1", "--port", "8765" `
    -RedirectStandardOutput (Join-Path $logs "relay.out.log") -RedirectStandardError (Join-Path $logs "relay.err.log")

# Tailscale: çalışmıyorsa başlat; HTTPS yayınını (yalnızca tailnet) ayarla
$state = (tailscale status --json | ConvertFrom-Json).BackendState
if ($state -ne "Running") { tailscale up | Out-Null }
tailscale serve --bg --https=443 http://127.0.0.1:8095 | Out-Null
tailscale serve --bg --https=8443 http://127.0.0.1:8765 | Out-Null
$dns = ((tailscale status --json | ConvertFrom-Json).Self.DNSName).TrimEnd(".")

Write-Host "Model yükleniyor (ilk açılış ~30-60 sn)..."
for ($i = 0; $i -lt 60; $i++) {
    try { $h = Invoke-RestMethod -Uri "http://127.0.0.1:8095/glasses/health" -TimeoutSec 2; if ($h.ready) { break } } catch {}
    Start-Sleep -Seconds 3
}
Write-Host ""
Write-Host "Hazır. Telefonda Ayarlar:"
Write-Host "  Argus Lens sunucusu : https://$dns"
Write-Host "  Aktarım adresi      : wss://${dns}:8443"
Write-Host "  Gözlük simülasyonu  : https://${dns}:8443/  (tarayıcıda)"
Write-Host "Durdurmak için: tailscale serve reset; ve 8095/8765 portlarındaki işlemleri kapatın."
