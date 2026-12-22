@echo off
setlocal
title HD Extended - RuneLite DEV - Jagex Accounts
cd /d "%~dp0"

echo Iniciando 117 HD e HD Extended 0.13.1 no RuneLite DEV.
echo Sem sessao salva, use Jagex Accounts ^> Add Jagex Account.
echo.

call gradlew.bat --no-daemon --max-workers=1 -PexistingJagexSession=true run
if errorlevel 1 (
    echo.
    echo Nao foi possivel iniciar o cliente. Consulte a mensagem acima.
    pause
    exit /b 1
)
endlocal
