@echo off
setlocal
cd /d "%~dp0"
set "SHOP_JAR=%~dp0KKShop.jar"
if not exist "%SHOP_JAR%" set "SHOP_JAR=%~dp0..\target\kkshop.jar"
if not exist "%SHOP_JAR%" (
  echo Build KKShop first. See README.md.
  pause
  exit /b 1
)
set "HOME_URL=http://127.0.0.1:4196"
powershell.exe -NoLogo -NoProfile -Command "try{$s=Invoke-RestMethod '%HOME_URL%/api/status' -TimeoutSec 2;if($s.version -eq '1.6.0' -and $s.ready){exit 0};exit 2}catch{exit 1}"
if errorlevel 2 (
  echo Another version is using port 4196. Close it first.
  pause
  exit /b 1
)
if not errorlevel 1 (
  start "" "%HOME_URL%/"
  exit /b 0
)
set "JAVA_BIN=java.exe"
if exist "%JAVA_HOME%\bin\java.exe" set "JAVA_BIN=%JAVA_HOME%\bin\java.exe"
for /d %%J in ("%ProgramFiles%\Java\jdk-21*") do if exist "%%J\bin\java.exe" set "JAVA_BIN=%%J\bin\java.exe"
echo Starting KKShop on %HOME_URL%/
echo Keep this window open. Press Ctrl+C to stop the demo.
start "" /b powershell.exe -NoLogo -NoProfile -Command "foreach($i in 1..45){Start-Sleep 1;try{if((Invoke-RestMethod 'http://127.0.0.1:4196/api/status' -TimeoutSec 2).ready -eq $true){Start-Process 'http://127.0.0.1:4196/';break}}catch{}}"
"%JAVA_BIN%" -jar "%SHOP_JAR%" --server.address=127.0.0.1 --server.port=4196 --spring.config.location=classpath:/application.properties "--spring.datasource.url=jdbc:h2:mem:kkshop;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=20000" --spring.datasource.username=sa --spring.datasource.password= --shop.demo=true --shop.lab=true --shop.redis=false --shop.rabbit=false --shop.timeout=30
if errorlevel 1 pause
