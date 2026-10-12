param([string]$NginxRoot = 'C:\ly-tsgl-nginx')
$ErrorActionPreference = 'Stop'
$exe = Join-Path $NginxRoot 'nginx.exe'
if (!(Test-Path -LiteralPath $exe)) { throw 'Nginx executable is missing.' }
if (Get-ScheduledTask -TaskName 'LY-TSGL-Nginx' -ErrorAction SilentlyContinue) { throw 'HTTPS task already exists; inspect before updating.' }
if (Get-NetTCPConnection -LocalPort 443 -State Listen -ErrorAction SilentlyContinue) { throw 'Port 443 is occupied; no service changed.' }
$certDir = Join-Path $NginxRoot 'cert'
& icacls.exe $certDir /inheritance:r /grant:r '*S-1-5-18:(OI)(CI)(F)' '*S-1-5-32-544:(OI)(CI)(F)' | Out-Null
if ($LASTEXITCODE -ne 0) { throw 'Could not protect certificate files.' }
foreach ($name in @('www.lytsgl.com.pem','www.lytsgl.com.key')) {
  & icacls.exe (Join-Path $certDir $name) /inheritance:r /grant:r '*S-1-5-18:(F)' '*S-1-5-32-544:(F)' | Out-Null
  if ($LASTEXITCODE -ne 0) { throw 'Could not set certificate file permissions.' }
}
Push-Location $NginxRoot
try {
  & $exe -t
  if ($LASTEXITCODE -ne 0) { throw 'Nginx configuration validation failed.' }
} finally { Pop-Location }
$action = New-ScheduledTaskAction -Execute $exe -Argument ('-p "' + ($NginxRoot -replace '\\','/') + '/" -c conf/nginx.conf') -WorkingDirectory $NginxRoot
$trigger = New-ScheduledTaskTrigger -AtStartup
$principal = New-ScheduledTaskPrincipal -UserId 'SYSTEM' -LogonType ServiceAccount -RunLevel Highest
$settings = New-ScheduledTaskSettingsSet -StartWhenAvailable -RestartCount 3 -RestartInterval (New-TimeSpan -Minutes 1) -ExecutionTimeLimit ([TimeSpan]::Zero) -MultipleInstances IgnoreNew
Register-ScheduledTask -TaskName 'LY-TSGL-Nginx' -Action $action -Trigger $trigger -Principal $principal -Settings $settings | Out-Null
if (!(Get-NetFirewallRule -Name 'LY-TSGL-HTTPS' -ErrorAction SilentlyContinue)) {
  New-NetFirewallRule -Name 'LY-TSGL-HTTPS' -DisplayName 'LY TSGL backend HTTPS' -Direction Inbound -Protocol TCP -LocalPort 443 -Action Allow | Out-Null
}
Start-ScheduledTask -TaskName 'LY-TSGL-Nginx'
Write-Output 'HTTPS startup requested.'
