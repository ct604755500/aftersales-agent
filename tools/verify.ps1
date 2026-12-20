param([switch]$Offline)
$ErrorActionPreference='Stop'
Set-Location -LiteralPath (Join-Path $PSScriptRoot '..')
$arguments=@('-B','-ntp')
if($Offline){
  $arguments+='-o'
  if(Test-Path -LiteralPath 'config/build-local.xml'){
    $arguments+=@('-gs','config/build-local.xml','-s','config/build-local.xml')
  } elseif(Test-Path -LiteralPath 'target/verify-m2/org/apache/maven'){
    $arguments+=('-Dmaven.repo.local='+(Join-Path $PWD 'target/verify-m2'))
  }
}
& mvn @arguments verify
if($LASTEXITCODE -ne 0){throw 'Maven verify failed'}
$jar=Get-ChildItem -LiteralPath target -Filter 'aftersales-agent-*.jar' | Select-Object -First 1
if(!$jar){throw 'Executable jar missing'}
$entries=& jar tf $jar.FullName
if($LASTEXITCODE -ne 0 -or !($entries -match '^BOOT-INF/classes/static/index.html$')){throw 'Missing SPA'}
if($entries -match '(aftersales-agent-local|vault-local|\.clixml|\.mv\.db|build-local)'){throw 'Local credential, database or config in jar'}
if(Get-Command node -ErrorAction SilentlyContinue){
 & node --check src/main/resources/static/care.js
 if($LASTEXITCODE -ne 0){throw 'JavaScript validation failed'}
}
Write-Output 'Verified build, bundled UI and packaging exclusions.'
