param([ValidateRange(1,30)][int]$Rounds=5)
$ErrorActionPreference='Stop'
Set-Location -LiteralPath (Split-Path -Parent $PSScriptRoot)
$headers=@{'X-Care'='1'}
$api='http://127.0.0.1:18197/api/'
if(Get-NetTCPConnection -State Listen -LocalPort 18197 -ErrorAction SilentlyContinue){throw 'busy'}
$runtime=Join-Path $PWD 'target/aftersales-agent-0.1.0-SNAPSHOT.jar'
$argsList=@('-jar',$runtime,'--spring.profiles.active=local','--server.port=18197','--server.address=127.0.0.1','--care.workflow.url=','--spring.datasource.url=jdbc:h2:mem:traceaudit;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1','--app.openviking.enabled=false','--app.policy-knowledge.enabled=false')
$proc=Start-Process -FilePath (Get-Command java.exe).Source -ArgumentList $argsList -WindowStyle Hidden -PassThru -RedirectStandardOutput "$PWD/target/traceaudit.log" -RedirectStandardError "$PWD/target/traceaudit.err"
try{
 for($i=0;$i -lt 50;$i++){
  if($proc.HasExited){throw 'stopped'}
  Start-Sleep -Milliseconds 500
  try{if((Invoke-RestMethod 'http://127.0.0.1:18197/actuator/health' -TimeoutSec 2).status -eq 'UP'){break}}catch{continue}
 }
 if((Get-NetTCPConnection -State Listen -LocalPort 18197).OwningProcess -ne $proc.Id){throw 'wrong instance'}

 $samples=@(Import-Csv -LiteralPath 'docs/plan-replay.tsv' -Delimiter "`t" -Encoding UTF8)
 if($samples.Count -ne 14){throw 'Expected 14 labelled turns'}
 $sessions=@{}
 $agents=@{}
 foreach($who in @('client','service')){
  $null=Invoke-RestMethod ($api+'login') -Method Post -Body (@{username=$who;password="local-$who"}|ConvertTo-Json) -ContentType 'application/json' -Headers $headers -SessionVariable testSession
  $sessions[$who]=$testSession
  $code=if($who -eq 'service'){'insights'}else{'care'}
  $agents[$who]=((Invoke-RestMethod ($api+'agents') -WebSession $testSession)|Where-Object code -eq $code|Select-Object -First 1).id
 }
 $stats=foreach($round in 0..$Rounds){
  foreach($sample in $samples){
    $who=($sample.身份和助手 -split ' ')[0]
    $body=@{model='rules';session="replay-$round-$($sample.会话组)";device='';content=$sample.用户原话;release=$agents[$who];credential=''}|ConvertTo-Json
    $watch=[Diagnostics.Stopwatch]::StartNew()
    $r=Invoke-RestMethod ($api+'chat') -WebSession $sessions[$who] -Method Post -Headers $headers -ContentType 'application/json;charset=utf-8' -Body ([Text.Encoding]::UTF8.GetBytes($body)) -TimeoutSec 30
    $watch.Stop()
    if(!$r.run -or !$r.answer){throw "Incomplete result $($sample.场景)"}
    if($round -gt 0){
      [pscustomobject]@{scene=$sample.场景;round=$round;ms=[math]::Round($watch.Elapsed.TotalMilliseconds,2);tasks=($r.plan.tasks|ForEach-Object {"$($_.device)/$($_.kind)/$($_.action)/$($_.status)"}) -join ','}
    }
  }
 }
 $stats|Export-Csv -Encoding utf8 -LiteralPath 'target/replay.csv'
 $ms=@($stats.ms|Sort-Object)
 "rules loopback HTTP n=$($ms.Count) p50=$($ms[[Math]::Ceiling($ms.Count*0.5)-1])ms p95=$($ms[[Math]::Ceiling($ms.Count*0.95)-1])ms max=$($ms[-1])ms"
}finally{if(!$proc.HasExited){Stop-Process -InputObject $proc}}
