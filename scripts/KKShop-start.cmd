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
set "HOME_URL=http://127.0.0.1:4180"
curl.exe --silent --fail --max-time 3 "%HOME_URL%/api/status" >nul 2>&1
if not errorlevel 1 (
  start "" "%HOME_URL%/"
  exit /b 0
)
set "JAVA_BIN=java.exe"
if exist "%JAVA_HOME%\bin\java.exe" set "JAVA_BIN=%JAVA_HOME%\bin\java.exe"
for /d %%J in ("%ProgramFiles%\Java\jdk-21*") do if exist "%%J\bin\java.exe" set "JAVA_BIN=%%J\bin\java.exe"
echo Starting KKShop on %HOME_URL%/
echo Keep this window open. Press Ctrl+C to stop the demo.
start "" /b powershell.exe -NoLogo -NoProfile -Command "foreach($i in 1..45){Start-Sleep 1;try{if((Invoke-RestMethod 'http://127.0.0.1:4180/api/status' -TimeoutSec 2).status -eq 'ok'){Start-Process 'http://127.0.0.1:4180/';break}}catch{}}"
"%JAVA_BIN%" -jar "%SHOP_JAR%" --server.address=127.0.0.1 --server.port=4180
if errorlevel 1 pause
