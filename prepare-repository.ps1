$ErrorActionPreference = 'Stop'
$projectRoot = $PSScriptRoot
& (Join-Path $projectRoot 'mvnw.cmd') -B -ntp package
if ($LASTEXITCODE -ne 0) { throw 'Maven 测试或构建失败，未更新仓库 JAR' }
$source = Join-Path $projectRoot 'target\shuyiji.jar'
$destination = Join-Path $projectRoot 'shuyiji.jar'
Copy-Item -LiteralPath $source -Destination $destination -Force
if ((Get-FileHash -LiteralPath $source -Algorithm SHA256).Hash -ne (Get-FileHash -LiteralPath $destination -Algorithm SHA256).Hash) {
  throw '仓库 JAR 与构建结果不一致'
}
Write-Output "已更新仓库部署文件：$destination"
