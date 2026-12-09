@echo off
rem Builds Skia's Windows DLL (build-bridges.sh) into %1, in MSVC's environment with Visual Studio's own clang-cl.
for /f "usebackq tokens=*" %%i in (`"%ProgramFiles(x86)%\Microsoft Visual Studio\Installer\vswhere.exe" -latest -property installationPath`) do set VS=%%i
call "%VS%\VC\Auxiliary\Build\vcvars64.bat" || exit /b 1
set "PATH=%VS%\VC\Tools\Llvm\x64\bin;%PATH%"
"%ProgramFiles%\Git\bin\bash.exe" "%~dp0build-bridges.sh" %1
