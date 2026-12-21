@echo off
setlocal
title HD Extended - Sessao Jagex existente
cd /d "%~dp0"

echo Iniciando 117 HD e HD Extended 0.2.1 com a sessao Jagex existente.
echo Os plugins do perfil normal foram importados para o perfil de teste.
echo O cliente de teste usa o arquivo de credenciais do RuneLite diretamente.
echo.

call gradlew.bat --no-daemon --max-workers=1 -PexistingJagexSession=true run
if errorlevel 1 (
    echo.
    echo Nao foi possivel iniciar o cliente. Consulte a mensagem acima.
    pause
    exit /b 1
)
endlocal
