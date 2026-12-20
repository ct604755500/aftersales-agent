[CmdletBinding()]
param(
 [ValidatePattern('^[a-zA-Z0-9.-]+$')][string]$VmHost,
 [switch]$EnableMemory,
 [switch]$CheckOnly
)
$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath (Split-Path -Parent $PSScriptRoot)
# 若未提供私有文件，Spring 仍可使用 application.yml 和环境变量。
$privateFile = Test-Path -LiteralPath config/aftersales-agent-local/remote/application.yml
$jar = 'target/aftersales-agent-0.1.0-SNAPSHOT.jar'
if (!(Test-Path -LiteralPath $jar)) { $jar='data/aftersales-agent.jar' }
if (!(Test-Path -LiteralPath $jar)) { throw 'Missing jar. Run tools/verify.ps1 first.' }
# 启动时只替换服务器地址，沿用原来的账号、密码、数据库名、端口和路径。网页请求不能改这个地址。
$opts = @('-jar',$jar,'--spring.profiles.active=remote')
if ($VmHost) {
 $opts += "--spring.datasource.url=jdbc:postgresql://${VmHost}:5432/after_sales"
 $opts += "--spring.data.redis.host=$VmHost"
 $opts += "--app.openviking.base-url=http://${VmHost}:1933"
 $opts += "--app.policy-knowledge.base-url=http://${VmHost}:18080/api/v1"
}
if ($EnableMemory) { $opts += '--app.openviking.enabled=true' }
if ($CheckOnly) {
 Write-Output 'Offline argument check only. No network request or credential validation.'
 if ($env:CARE_PRIVATE_CONFIG) { Write-Output 'Using a custom configuration location.' }
 elseif ($privateFile) { Write-Output 'Found config/aftersales-agent-local/remote/application.yml.' }
 else { Write-Output 'No private file. Provide credentials through environment variables.' }
 Write-Output $opts
 exit 0
}
if (!$env:CARE_MASTER_KEY -and (Test-Path -LiteralPath config/vault-local.key)){
 $env:CARE_MASTER_KEY = (Get-Content -LiteralPath config/vault-local.key -Raw).Trim()
}
# 需要远程密码时在终端输入。脚本不会设置默认密码，也不会把密码写进 Java 启动命令。
foreach($role in @('ADMIN','SERVICE','CLIENT','OTHER','TECHNICAL','COMMERCIAL','FINANCE')){
 $name="CARE_${role}_PASSWORD"
 if(![Environment]::GetEnvironmentVariable($name)){
  $secure=Read-Host "Password for $role (leave empty to disable)" -AsSecureString
  if($secure.Length -gt 0){
   $value=[System.Net.NetworkCredential]::new('', $secure).Password
   [Environment]::SetEnvironmentVariable($name,$value,'Process')
   $value=$null
  }
 }
}
if(!$env:CARE_ADMIN_PASSWORD -and !$env:CARE_CLIENT_PASSWORD -and !$env:CARE_SERVICE_PASSWORD -and !$env:CARE_OTHER_PASSWORD){throw 'All remote sign-ins disabled.'}
& java @opts
exit $LASTEXITCODE
