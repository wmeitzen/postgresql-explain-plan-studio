@echo off
setlocal
for /f "delims=" %%F in ('dir /b /a-d /o-d "%~dp0postgresql-explain-plan-studio-*.jar" 2^>nul') do (
	set "jar=%%F"
	goto :launch
)
echo No PostgreSQL Explain Plan Studio JAR found. >&2
pause
exit /b 1

:launch
rem "C:\Program Files\Java\jdk-17.0.21.0.3\bin\java.exe" -jar "%~dp0%jar%"
java.exe -jar "%~dp0%jar%"

set "exitCode=%errorlevel%"
if not "%exitCode%"=="0" (
	echo Application exited with code %exitCode%. >&2
	pause
)
exit /b %exitCode%
