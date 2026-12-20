[CmdletBinding()]
param([ValidateSet('flux','call')][string]$ResponseMode='flux')
$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath (Split-Path -Parent $PSScriptRoot)
if(Get-NetTCPConnection -State Listen -LocalPort 18196 -ErrorAction SilentlyContinue) {throw '18196 is occupied. Refusing to test an existing server.'}
# 只让测试进程读取本地替身配置，脚本退出时恢复原来的进程环境。
$testSettings=@{
    CARE_TEST_MODEL_PORT='18197'
    APP_AGENT_MODEL_NAME='browser-contract'
    APP_AGENT_BASE_URL='http://127.0.0.1:18197/v1'
    APP_AGENT_API_KEY=$null
    DASHSCOPE_API_KEY='local-browser-fixture'
    APP_AGENT_MAX_TOKENS='4096'
    APP_AGENT_RESPONSE_MODE=$ResponseMode
    CARE_URL='http://127.0.0.1:18196'
}
$originalSettings=@{}
# PowerShell 将空变量传给 .NET 时可能得到空字符串，进而覆盖 YAML 内正确的密钥引用。
function Set-BrowserTestEnvironment([string]$Name, [object]$Value) {
    if ($null -eq $Value) {
        Remove-Item -LiteralPath "Env:$Name" -ErrorAction SilentlyContinue
    } else {
        [Environment]::SetEnvironmentVariable($Name,$Value,'Process')
    }
}
$runtime=Join-Path $PWD 'target/test-aftersales-agent-runtime.jar'
Copy-Item -LiteralPath 'target/aftersales-agent-0.1.0-SNAPSHOT.jar' -Destination $runtime
# 测试使用临时内存数据库，并替换审批服务地址，避免测试申请进入真实审批流程。
$javaArgs=@('-jar',('"' + $runtime + '"'),'--spring.profiles.active=local','--server.port=18196','--server.address=127.0.0.1','--care.workflow.url=','--spring.datasource.url=jdbc:h2:mem:browser;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1')
$proc=$null
try {
    foreach($name in $testSettings.Keys){
        $originalSettings[$name]=[Environment]::GetEnvironmentVariable($name,'Process')
        Set-BrowserTestEnvironment -Name $name -Value $testSettings[$name]
    }
    $proc=Start-Process -FilePath (Get-Command java.exe).Source -ArgumentList $javaArgs -WindowStyle Hidden -PassThru -RedirectStandardOutput "$PWD/target/browser.log" -RedirectStandardError "$PWD/target/browser.err"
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
    foreach($name in $originalSettings.Keys){
        Set-BrowserTestEnvironment -Name $name -Value $originalSettings[$name]
    }
    if($proc -and !$proc.HasExited){Stop-Process -InputObject $proc}
}
