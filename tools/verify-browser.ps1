[CmdletBinding()]
param()
$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath (Split-Path -Parent $PSScriptRoot)
if(Get-NetTCPConnection -State Listen -LocalPort 18196 -ErrorAction SilentlyContinue) {throw '18196 is occupied. Refusing to test an existing server.'}
$env:CARE_URL='http://127.0.0.1:18196'
$runtime=Join-Path $PWD 'target/test-aftersales-agent-runtime.jar'
Copy-Item -LiteralPath 'target/aftersales-agent-0.1.0-SNAPSHOT.jar' -Destination $runtime
# 测试使用临时内存数据库，并替换审批服务地址，避免测试申请进入真实审批流程。
$javaArgs=@('-jar',('"' + $runtime + '"'),'--spring.profiles.active=local','--server.port=18196','--server.address=127.0.0.1','--care.workflow.url=','--spring.datasource.url=jdbc:h2:mem:browser;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1')
$proc=Start-Process -FilePath (Get-Command java.exe).Source -ArgumentList $javaArgs -WindowStyle Hidden -PassThru -RedirectStandardOutput "$PWD/target/browser.log" -RedirectStandardError "$PWD/target/browser.err"
try {
    # 数据库初始化有时较慢。等服务能响应请求后再打开测试页面。
    $ready=$false
    for($i=0;$i -lt 90;$i++){
        if($proc.HasExited){throw 'Application stopped. Check target/browser.log'}
        Start-Sleep -Milliseconds 500
        try {
            $state=Invoke-RestMethod -Uri "$env:CARE_URL/actuator/health" -TimeoutSec 2
            if($state.status -eq 'UP'){ $ready=$true; break }
        } catch {continue}
    }
    if(!$ready){throw 'Timed out waiting for application health'}
    $owner=Get-NetTCPConnection -State Listen -LocalPort 18196
    if($owner.OwningProcess -ne $proc.Id){throw 'Unexpected browser test process'}
    node tools/browser.cjs
    if($LASTEXITCODE -ne 0){throw 'Browser tests failed'}
} finally {
    if(!$proc.HasExited){Stop-Process -InputObject $proc}
}
