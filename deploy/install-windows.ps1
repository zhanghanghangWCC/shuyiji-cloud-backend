param([string]$JavaPath = 'java.exe')
$ErrorActionPreference = 'Stop'
$identity = [Security.Principal.WindowsIdentity]::GetCurrent()
if (!(New-Object Security.Principal.WindowsPrincipal($identity)).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)) { throw 'Run this installer as Administrator.' }
$resolvedJava = (Get-Command $JavaPath -ErrorAction Stop).Source
if (!(Test-Path -LiteralPath (Join-Path $PSScriptRoot 'shuyiji.jar'))) { throw 'Missing shuyiji.jar' }
if (!(Test-Path -LiteralPath (Join-Path $PSScriptRoot '.env'))) { throw 'Configure .env before installation.' }
$existing = Get-ScheduledTask -TaskName 'LY-TSGL-Backend' -ErrorAction SilentlyContinue
if ($existing) { throw 'LY-TSGL-Backend already exists. Inspect its configuration before updating.' }
if (Get-NetTCPConnection -LocalPort 80 -State Listen -ErrorAction SilentlyContinue) { throw 'Port 80 is already in use. Inspect the existing service before deployment.' }
$entry = Join-Path $PSScriptRoot 'start-windows.ps1'
$argsText = '-NoProfile -NonInteractive -ExecutionPolicy Bypass -File "' + $entry + '" -JavaPath "' + $resolvedJava + '"'
$action = New-ScheduledTaskAction -Execute 'powershell.exe' -Argument $argsText -WorkingDirectory $PSScriptRoot
$trigger = New-ScheduledTaskTrigger -AtStartup
$principal = New-ScheduledTaskPrincipal -UserId 'SYSTEM' -LogonType ServiceAccount -RunLevel Highest
$settings = New-ScheduledTaskSettingsSet -StartWhenAvailable -RestartCount 3 -RestartInterval (New-TimeSpan -Minutes 1) -ExecutionTimeLimit ([TimeSpan]::Zero) -MultipleInstances IgnoreNew
Register-ScheduledTask -TaskName 'LY-TSGL-Backend' -Action $action -Trigger $trigger -Principal $principal -Settings $settings | Out-Null
if (!(Get-NetFirewallRule -Name 'LY-TSGL-HTTP' -ErrorAction SilentlyContinue)) {
  New-NetFirewallRule -Name 'LY-TSGL-HTTP' -DisplayName 'LY TSGL backend HTTP' -Direction Inbound -Protocol TCP -LocalPort 80 -Action Allow | Out-Null
}
Start-ScheduledTask -TaskName 'LY-TSGL-Backend'
Write-Output 'Backend startup requested. Verify http://127.0.0.1/api/health and the task status.'
