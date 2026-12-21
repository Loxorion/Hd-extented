@echo off
setlocal
title 117hd Extended - RuneLite de desenvolvimento
cd /d "%~dp0"

echo Iniciando 117 HD e 117hd Extended 0.13.1 no cliente de desenvolvimento.
echo Os plugins do perfil normal foram importados para o perfil de teste.
echo O perfil de teste fica em build\dev-home.
echo Use Jagex Accounts ^> Add Jagex Account para autenticar sua conta.
echo.

call gradlew.bat --no-daemon --max-workers=1 run
if errorlevel 1 (
    echo.
    echo Nao foi possivel iniciar o cliente. Consulte a mensagem acima.
    pause
    exit /b 1
)
endlocal
