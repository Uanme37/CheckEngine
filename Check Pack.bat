@echo off
rem Check Engine: drag a modpack folder (e.g. a CurseForge instance) onto this file to check it before launching.
rem Works on any PC that has played modern modded Minecraft: it borrows the Java 17/21 that the launchers install.
setlocal EnableExtensions
rem Programs are never taken from the folder this happens to run in.
set "NoDefaultCurrentDirectoryInExePath=1"

rem --- Find the Check Engine program: next to this file (download), or in the project's build folder (dev).
set "JAR="
for %%F in ("%~dp0checkengine-cli*.jar") do set "JAR=%%~fF"
if not defined JAR for %%F in ("%~dp0cli\build\libs\checkengine-cli*.jar") do set "JAR=%%~fF"
if not defined JAR (
    echo Can't find checkengine-cli.jar. Keep it in the same folder as this file.
    pause
    exit /b 2
)

rem --- Find a Java that can run it (17 or newer). The first one that works wins.
set "JAVA="
for %%J in (
    "%USERPROFILE%\curseforge\minecraft\Install\runtime\java-runtime-delta\windows-x64\java-runtime-delta\bin\java.exe"
    "%USERPROFILE%\curseforge\minecraft\Install\runtime\java-runtime-epsilon\windows-x64\java-runtime-epsilon\bin\java.exe"
    "%USERPROFILE%\curseforge\minecraft\Install\runtime\java-runtime-gamma\windows-x64\java-runtime-gamma\bin\java.exe"
    "%APPDATA%\.minecraft\runtime\java-runtime-delta\windows-x64\java-runtime-delta\bin\java.exe"
    "%APPDATA%\.minecraft\runtime\java-runtime-gamma\windows-x64\java-runtime-gamma\bin\java.exe"
    "%LOCALAPPDATA%\Packages\Microsoft.4297127D64EC6_8wekyb3d8bbwe\LocalCache\Local\runtime\java-runtime-delta\windows-x64\java-runtime-delta\bin\java.exe"
    "%JAVA_HOME%\bin\java.exe"
    "java.exe"
) do call :try %%J
if not defined JAVA (
    for /d %%D in ("%USERPROFILE%\.gradle\jdks\*21*") do call :try "%%D\bin\java.exe"
)
if not defined JAVA (
    echo Couldn't find Java 17 or newer. Launch any Minecraft 1.20 or 1.21 modpack once in CurseForge so it installs it, then try again.
    pause
    exit /b 2
)

set "PACK=%~1"
rem The program then leaves out tips about words only its command line takes.
set "CHECK_PACK_BAT=1"
set "BAT=%~f0"
set "BATNAME=%~nx0"

rem --- Windows drops a folder like Rock&Stone without quotes: only "Rock" gets here, and the rest of the name would run
rem     as a command after this file. So an "&" that isn't in the folder's name (or this file's) stops it, and "exit"
rem     closes the whole window before that second half gets its turn.
setlocal EnableDelayedExpansion
set "SPLIT="
set "LINE=!CMDCMDLINE!"
if "!LINE:%BATNAME%=!"=="!LINE!" set "LINE="
if defined LINE for /f "delims=" %%P in ("!BAT!") do set LINE=!LINE:"%%P"=!
if defined LINE if defined PACK for /f "delims=" %%P in ("!PACK!") do set LINE=!LINE:"%%P"=!
if defined LINE if not "!LINE:&=!"=="!LINE!" set "SPLIT=1"
endlocal & set "SPLIT=%SPLIT%"
if defined SPLIT (
    echo The folder's name has an "&" in it, and Windows cut the name off there. Nothing was checked.
    echo Rename the folder, or double-click "Check Pack.bat" and paste the folder's path.
    pause
    exit 2
)

if not defined PACK (
    echo Drag a modpack folder onto "Check Pack.bat", or paste its path here.
    set /p "PACK=Modpack folder: "
)
if defined PACK set "PACK=%PACK:"=%"
if defined PACK set "PACK=%PACK:/=\%"
:trim
if not defined PACK (
    echo No folder was given. Nothing was checked.
    pause
    exit /b 2
)
if "%PACK:~-1%"==" " set "PACK=%PACK:~0,-1%" & goto trim
if "%PACK:~-1%"=="\" set "PACK=%PACK:~0,-1%" & goto trim

rem --- A pack export (.zip / .mrpack): check it before uploading.
set "EXPORT="
if /i "%PACK:~-4%"==".zip" set "EXPORT=1"
if /i "%PACK:~-7%"==".mrpack" set "EXPORT=1"
if defined EXPORT if not exist "%PACK%" (
    echo.
    echo That file doesn't exist. Check its name and drop it again.
    echo Nothing was checked.
    pause
    exit /b 2
)
if defined EXPORT (
    echo.
    "%JAVA%" -jar "%JAR%" exportcheck "%PACK%"
    echo.
    pause
    exit /b
)

if not exist "%PACK%\" (
    echo.
    echo That folder doesn't exist. Check its name and drop it again.
    echo Nothing was checked.
    pause
    exit /b 2
)
rem --- Prism Launcher keeps the game's own files one folder down.
if not exist "%PACK%\mods\" (
    if exist "%PACK%\minecraft\mods\" (
        set "PACK=%PACK%\minecraft"
    ) else if exist "%PACK%\.minecraft\mods\" set "PACK=%PACK%\.minecraft"
)

if exist "%PACK%\checkengine\strip-mine.properties" call :stripcheck
if exist "%PACK%\checkengine\undo-new-mods.properties" call :putback
if exist "%PACK%\checkengine\go-back.properties" call :goputback
echo.
"%JAVA%" -jar "%JAR%" scan "%PACK%" --out "%PACK%\checkengine\check-report.txt"
set "RESULT=%ERRORLEVEL%"
echo.
if "%RESULT%"=="0" (
    echo Looks good to launch.
) else if "%RESULT%"=="1" (
    echo Fix the problems above before launching, or the game will probably crash while loading.
) else if "%RESULT%"=="3" (
    echo Nothing was checked: Check Engine checks the mods of NeoForge and Forge modpacks, and found none here.
    if not exist "%PACK%\crash-reports\*.txt" (
        pause
        exit /b 3
    )
) else (
    echo Couldn't check that folder. Is it a modpack folder with a mods folder inside? Nothing was checked.
)

rem --- Mods that flood the game log (only shown when some do).
"%JAVA%" -jar "%JAR%" logs "%PACK%" > "%TEMP%\checkengine-logs.txt" 2>nul
if errorlevel 1 (
    echo.
    type "%TEMP%\checkengine-logs.txt"
)
del "%TEMP%\checkengine-logs.txt" >nul 2>&1

rem --- The same ingot or ore from several mods (only shown when there is some).
"%JAVA%" -jar "%JAR%" materials "%PACK%" > "%TEMP%\checkengine-materials.txt" 2>nul
if errorlevel 1 (
    echo.
    type "%TEMP%\checkengine-materials.txt"
)
del "%TEMP%\checkengine-materials.txt" >nul 2>&1

echo.
echo Want to check it against a server? Drag the server's folder or its server pack .zip into this window,
rem empty first: a PC can have a setting of this name, and that isn't an answer
set "SERVER="
set /p "SERVER=then press Enter (or just press Enter to skip): "
if defined SERVER call :compare

if exist "%PACK%\crash-reports\*.txt" call :crash

echo.
set "HELP="
set /p "HELP=Asking someone for help? Make one file with the reports and logs to send them (y/n): "
if /i "%HELP%"=="y" call :export
echo.
pause
exit /b

:export
echo.
"%JAVA%" -jar "%JAR%" export "%PACK%"
rem Windows' own explorer, by its full path: "start" would run a checkengine.bat lying next to the folder
if not errorlevel 1 "%SystemRoot%\explorer.exe" "%PACK%\checkengine"
exit /b

:compare
set "SERVER=%SERVER:"=%"
echo.
if not exist "%SERVER%" (
    echo That server folder or file doesn't exist. Nothing was compared.
    exit /b
)
"%JAVA%" -jar "%JAR%" compare "%PACK%" "%SERVER%"
exit /b

:crash
echo.
set "SHOW="
set /p "SHOW=This modpack has crashed before. Explain its last crash? (y/n): "
if /i not "%SHOW%"=="y" exit /b
"%JAVA%" -jar "%JAR%" crash "%PACK%"
rem 4: a test crash (F3+C), so there is no mod to look for and nothing to go back from
if "%ERRORLEVEL%"=="4" exit /b
echo.
"%JAVA%" -jar "%JAR%" goback "%PACK%" list && goto dig
rem a launcher Check Engine hasn't been tried in: no offer to switch mods, the tool says why (0.31)
"%JAVA%" -jar "%JAR%" launcher "%PACK%" >nul || goto nofix
set "UNDO="
set /p "UNDO=Go back to when it worked? Nothing is deleted (y = mods and mod settings, m = mods only, n = no): "
if /i "%UNDO%"=="y" "%JAVA%" -jar "%JAR%" goback "%PACK%" go & exit /b
if /i "%UNDO%"=="m" "%JAVA%" -jar "%JAR%" goback "%PACK%" go-mods & exit /b
echo.
:dig
"%JAVA%" -jar "%JAR%" launcher "%PACK%" >nul || goto nofix
set "DIG="
set /p "DIG=Not sure which mod causes it? Find the Bad Mod can find it, one launch per round (y/n): "
if /i "%DIG%"=="y" "%JAVA%" -jar "%JAR%" findbadmod "%PACK%"
exit /b

:nofix
echo.
"%JAVA%" -jar "%JAR%" launcher "%PACK%"
exit /b

:putback
echo.
echo Undo new mods switched some mods off in this modpack.
set "BACK="
set /p "BACK=Switch them back on? (y/n): "
if /i "%BACK%"=="y" "%JAVA%" -jar "%JAR%" newmods "%PACK%" putback
exit /b

:goputback
echo.
echo Go back put this modpack back to when it last worked.
set "BACK="
set /p "BACK=Put it back the way you had it before that? (y/n): "
if /i "%BACK%"=="y" "%JAVA%" -jar "%JAR%" goback "%PACK%" putback
exit /b

:stripcheck
findstr /b /c:"status=RUNNING" /c:"status=PENDING" "%PACK%\checkengine\strip-mine.properties" >nul 2>&1 || exit /b
echo.
echo A Find the Bad Mod search is running for this modpack.
"%JAVA%" -jar "%JAR%" findbadmod "%PACK%"
echo.
pause
exit

:try
if defined JAVA exit /b
if not "%~1"=="java.exe" if not exist "%~1" exit /b
"%~1" -jar "%JAR%" --help >nul 2>&1 && set "JAVA=%~1"
exit /b
