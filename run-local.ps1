$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath $PSScriptRoot
# 从本机配置读取供应商密钥，不回显凭据；本地模式不会连接云数据库。
$configPath = Join-Path $PSScriptRoot '.env'
if (Test-Path -LiteralPath $configPath) {
  foreach ($line in Get-Content -LiteralPath $configPath) {
    if ($line -match '^(WECHAT_APP_ID|WECHAT_APP_SECRET|TANSHU_API_KEY|ADMIN_OPENIDS)=(.*)$') {
      [Environment]::SetEnvironmentVariable($Matches[1], $Matches[2], 'Process')
    }
  }
}
& java -jar (Join-Path $PSScriptRoot 'target\shuyiji.jar') --spring.profiles.active=local --server.port=8080
exit $LASTEXITCODE
