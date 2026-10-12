param([string]$JavaPath = 'java.exe')
$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath $PSScriptRoot
$envFile = Join-Path $PSScriptRoot '.env'
if (!(Test-Path -LiteralPath $envFile)) { throw 'Missing .env: copy aliyun.env.example to .env and configure it first.' }
foreach ($line in Get-Content -LiteralPath $envFile) {
  if ($line -match '^([A-Z][A-Z0-9_]*)=(.*)$') {
    [Environment]::SetEnvironmentVariable($Matches[1], $Matches[2], 'Process')
  }
}
foreach ($name in @('MYSQL_ADDRESS','MYSQL_DATABASE','MYSQL_USERNAME','MYSQL_PASSWORD')) {
  if (![Environment]::GetEnvironmentVariable($name, 'Process')) { throw "Missing required setting: $name" }
}
$logDir = Join-Path $PSScriptRoot 'logs'
New-Item -ItemType Directory -Path $logDir -Force | Out-Null
& $JavaPath -jar (Join-Path $PSScriptRoot 'shuyiji.jar') 1>> (Join-Path $logDir 'backend.out.log') 2>> (Join-Path $logDir 'backend.err.log')
exit $LASTEXITCODE
