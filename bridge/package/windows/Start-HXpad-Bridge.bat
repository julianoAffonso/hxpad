@echo off
rem Double-click: starts the Bridge in a window, so its address and pairing code can be seen. Ctrl-C stops it.
cd /d "%~dp0"
"%~dp0hxpad-bridge\hxpad-bridge.exe"
echo.
echo The Bridge stopped. Press a key to close this window.
pause >nul
