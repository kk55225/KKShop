param([Parameter(Mandatory)][string]$Bin,[string]$Scratch="target",[switch]$Benchmark,[switch]$HttpLoad)
$ErrorActionPreference='Stop'
if($Benchmark -and $HttpLoad){throw 'Run the SQL and HTTP tests separately.'}
if($HttpLoad -and !(Test-Path -LiteralPath (Join-Path $PSScriptRoot '../target/kkshop.jar'))){throw 'Build the JAR before testing HTTP.'}
Set-Location (Join-Path $PSScriptRoot '..')
$dir=New-Item -ItemType Directory -Path (Join-Path $Scratch ('qa-'+[guid]::NewGuid().ToString('N')))
$daemon=Join-Path $Bin 'mysqld.exe'
$client=Join-Path $Bin 'mysql.exe'
$init=Start-Process -FilePath $daemon -ArgumentList @('--no-defaults','--initialize-insecure',("--datadir=`"$dir`"")) -WindowStyle Hidden -Wait -PassThru
if($init.ExitCode){throw 'init failed'}
$listener=[Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback,0)
$listener.Start()
$port=$listener.LocalEndpoint.Port
$listener.Stop()
$server=Start-Process -FilePath $daemon -ArgumentList @('--no-defaults',("--datadir=`"$dir`""),'--bind-address=127.0.0.1',"--port=$port",'--mysqlx=OFF','--console') -WindowStyle Hidden -PassThru -RedirectStandardError (Join-Path $dir 'qa-server.err')
$originalUrl=$env:TEST_DB_URL
$originalUser=$env:TEST_DB_USER
$originalPassword=$env:TEST_DB_PASSWORD
try {
 $argsDB=@('--no-defaults','--host=127.0.0.1',"--port=$port",'--user=root')
 $env:TEST_DB_PASSWORD=[guid]::NewGuid().ToString('N')
 for($i=0;$i -lt 25;$i++){
  Start-Sleep -Seconds 1
  if($server.HasExited){throw 'db stopped'}
  "ALTER USER 'root'@'localhost' IDENTIFIED BY '$env:TEST_DB_PASSWORD';CREATE DATABASE kkshop_test;" | & $client @argsDB
  if(!$LASTEXITCODE){break}
 }
 if($LASTEXITCODE){throw 'db creation failed'}
 $env:TEST_DB_USER='root'
 $env:TEST_DB_URL="jdbc:mysql://127.0.0.1:$port/kkshop_test?useSSL=false&allowPublicKeyRetrieval=true&connectionTimeZone=Asia/Shanghai"
 if($HttpLoad){
  $oldFlag=$env:KKSHOP_LOAD
  try {
   $env:KKSHOP_LOAD='disposable'
   node ./scripts/http-load.mjs
  } finally { $env:KKSHOP_LOAD=$oldFlag }
 } elseif($Benchmark) {
  $env:TEST_DB_URL += '&rewriteBatchedStatements=true'
  mvn -B -ntp test '-Dtest=PaginationBenchmark'
 } else {
  mvn -B -ntp test
 }
 if($LASTEXITCODE){throw 'tests failed'}
} finally {
 try {
 if(!$server.HasExited){
    $previous=$env:MYSQL_PWD
    try {
      $env:MYSQL_PWD=$env:TEST_DB_PASSWORD
      'SHUTDOWN;' | & $client @argsDB
    } finally {
      $env:MYSQL_PWD=$previous
      if(!$server.WaitForExit(12000)){$server.Kill($true);$server.WaitForExit()}
    }
  }
 } finally {
   $env:TEST_DB_URL=$originalUrl
   $env:TEST_DB_USER=$originalUser
   $env:TEST_DB_PASSWORD=$originalPassword
 }
}
