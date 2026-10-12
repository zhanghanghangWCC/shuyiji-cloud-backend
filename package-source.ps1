$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression
$sourceRoot = $PSScriptRoot
$maven = Join-Path $sourceRoot 'mvnw.cmd'
& $maven -B -ntp package
if ($LASTEXITCODE -ne 0) { throw '本地 Maven 测试或打包失败，未生成云托管部署包' }
$jar = Join-Path $sourceRoot 'target\shuyiji.jar'
if (-not (Test-Path -LiteralPath $jar)) { throw '本地 JAR 不存在，未生成云托管部署包' }
$outputDir = Join-Path (Split-Path $sourceRoot -Parent) 'dist'
New-Item -ItemType Directory -Force -Path $outputDir | Out-Null
$output = Join-Path $outputDir 'shuyiji-springboot-cloud.zip'
$files = @('pom.xml','Dockerfile','.dockerignore','.gitignore','.env.example','container.config.json','README.md','README.upstream.md','LICENSE','mvnw','mvnw.cmd','run-local.ps1','package-source.ps1')
foreach ($folder in @('src','deploy','.mvn')) {
  $files += Get-ChildItem -LiteralPath (Join-Path $sourceRoot $folder) -File -Recurse | ForEach-Object { $_.FullName.Substring($sourceRoot.Length + 1) }
}
$secretValues = @()
$localConfig = Join-Path $sourceRoot '.env'
if (Test-Path -LiteralPath $localConfig) {
  foreach ($line in Get-Content -LiteralPath $localConfig) {
    if ($line -match '^(MYSQL_PASSWORD|WECHAT_APP_SECRET|TANSHU_API_KEY)=(.+)$') { $secretValues += $Matches[2] }
  }
}
# 检查允许列表中的文本文件，不回显敏感内容。
foreach ($file in $files) {
  $contents = [IO.File]::ReadAllText((Join-Path $sourceRoot $file))
  foreach ($secret in $secretValues) { if ($contents.Contains($secret)) { throw "部署文件包含本机凭据：$file" } }
}
$stream = [IO.File]::Open($output, [IO.FileMode]::Create)
$zip = [IO.Compression.ZipArchive]::new($stream,[IO.Compression.ZipArchiveMode]::Create)
try {
  foreach ($file in $files) {
    $entry = $zip.CreateEntry($file.Replace('\','/'))
    $target = $entry.Open()
    try { $bytes = [IO.File]::ReadAllBytes((Join-Path $sourceRoot $file)); $target.Write($bytes,0,$bytes.Length) } finally { $target.Dispose() }
  }
  $entry = $zip.CreateEntry('shuyiji.jar')
  $target = $entry.Open()
  try { $bytes = [IO.File]::ReadAllBytes($jar); $target.Write($bytes,0,$bytes.Length) } finally { $target.Dispose() }
} finally { $zip.Dispose(); $stream.Dispose() }
Write-Output "已生成云托管部署包：$output（$($files.Count) 个源码文件及本地构建的 JAR，不含本机凭据或数据）"
