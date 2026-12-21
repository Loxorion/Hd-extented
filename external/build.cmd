@echo off
setlocal
cd /d "%~dp0"
for /f "usebackq tokens=*" %%v in (`"%ProgramFiles(x86)%\Microsoft Visual Studio\Installer\vswhere.exe" -latest -products * -requires Microsoft.VisualStudio.Component.VC.Tools.x86.x64 -property installationPath`) do set "VSTOOLS=%%v"
if not defined VSTOOLS exit /b 1
call "%VSTOOLS%\Common7\Tools\VsDevCmd.bat" -arch=x64 -host_arch=x64 -no_logo || exit /b 1
if not defined HD_DISPLAY_NAME for /f "tokens=2 delims==" %%a in ('findstr /b version= ..\runelite-plugin.properties') do set "HD_DISPLAY_NAME=HD-Extended-%%a.exe"
if not exist bin mkdir bin
fxc /nologo /O3 /T vs_5_0 /E Triangle /Vn vertexCode /Fh bin\vertex.h display.hlsl || exit /b 1
fxc /nologo /O3 /T ps_5_0 /E Flow /Vn flowCode /Fh bin\flow.h display.hlsl || exit /b 1
fxc /nologo /O3 /T ps_5_0 /E GlobalMotion /Vn globalCode /Fh bin\global.h display.hlsl || exit /b 1
fxc /nologo /O3 /T ps_5_0 /E Refine /Vn refineCode /Fh bin\refine.h display.hlsl || exit /b 1
fxc /nologo /O3 /T ps_5_0 /E CaptureToSdr /Vn captureCode /Fh bin\capture.h display.hlsl || exit /b 1
fxc /nologo /O3 /T ps_5_0 /E Output /Vn outputCode /Fh bin\output.h display.hlsl || exit /b 1
cl /nologo /std:c++20 /permissive- /EHsc /O2 /MT /utf-8 /W4 /DUNICODE /D_UNICODE /DNOMINMAX /Fo:bin\ /Fe:bin\%HD_DISPLAY_NAME% main.cpp /link /SUBSYSTEM:WINDOWS /ENTRY:wmainCRTStartup windowsapp.lib d3d11.lib dxgi.lib dcomp.lib dwmapi.lib user32.lib gdi32.lib
exit /b %errorlevel%
