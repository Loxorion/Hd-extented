@echo off
setlocal
cd /d "%~dp0"
for /f "usebackq tokens=*" %%v in (`"%ProgramFiles(x86)%\Microsoft Visual Studio\Installer\vswhere.exe" -latest -products * -requires Microsoft.VisualStudio.Component.VC.Tools.x86.x64 -property installationPath`) do set "VSTOOLS=%%v"
if not defined VSTOOLS exit /b 1
call "%VSTOOLS%\Common7\Tools\VsDevCmd.bat" -arch=x64 -host_arch=x64 -no_logo || exit /b 1
if not exist bin mkdir bin
fxc /nologo /O3 /T vs_5_0 /E Triangle /Vn vertexCode /Fh bin\vertex.h display.hlsl || exit /b 1
fxc /nologo /O3 /T ps_5_0 /E Flow /Vn flowCode /Fh bin\flow.h display.hlsl || exit /b 1
fxc /nologo /O3 /T ps_5_0 /E Output /Vn outputCode /Fh bin\output.h display.hlsl || exit /b 1
cl /nologo /std:c++20 /permissive- /EHsc /O2 /MT /utf-8 /W4 /DUNICODE /D_UNICODE /DNOMINMAX /Fo:bin\ /Fe:bin\HD-Extended-Externo.exe main.cpp /link /SUBSYSTEM:WINDOWS /ENTRY:wmainCRTStartup windowsapp.lib d3d11.lib dxgi.lib dcomp.lib dwmapi.lib user32.lib gdi32.lib
exit /b %errorlevel%
