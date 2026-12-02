@echo off
chcp 65001 >nul
echo ============================================================================
echo   Matrix Studio Pro v3.1 (ESP32-S3 Super Mini + Dual Qiangli Q2.5 Pro)
echo   72.16 Hz Pure-Glow 1:1 / 16-bit LCD_CAM + GDMA / AP+STA Wi-Fi Studio
echo ============================================================================
echo.

set SKETCH=%~dp0matrix_128x128_TrueColor_Brightness_Studio\matrix_128x128_TrueColor_Brightness_Studio.ino
set ARDUINO_CLI=%LOCALAPPDATA%\Programs\Arduino IDE\resources\app\lib\backend\resources\arduino-cli.exe
set PORT=COM11
set FQBN=esp32:esp32:esp32s3:FlashMode=dio,CDCOnBoot=cdc,PSRAM=enabled,FlashSize=4M

set /p PORT="Enter COM port / Введите COM-порт [default=COM11]: "

if not exist "%ARDUINO_CLI%" (
    where arduino-cli >nul 2>nul
    if errorlevel 1 (
        echo [ERROR] arduino-cli not found at "%ARDUINO_CLI%" or in PATH.
        pause
        exit /b 1
    )
    set ARDUINO_CLI=arduino-cli
)

echo.
echo [1/2] Compiling %SKETCH% (DIO 80MHz, USB CDC, QSPI PSRAM, 4MB)...
"%ARDUINO_CLI%" compile --fqbn %FQBN% "%SKETCH%"
if errorlevel 1 (
    echo [ERROR] Compilation failed! / Ошибка компиляции!
    pause
    exit /b 1
)

echo.
echo [2/2] Uploading to %PORT%...
"%ARDUINO_CLI%" upload -p %PORT% --fqbn %FQBN% "%SKETCH%"
if errorlevel 1 (
    echo [ERROR] Upload failed! Check %PORT% and close any Serial Monitor.
    pause
    exit /b 1
)

echo.
echo ============================================================================
echo   UPLOAD SUCCESSFUL! / ПРОШИВКА УСПЕШНО ЗАГРУЖЕНА!
echo   Wi-Fi AP: "matrix 128x128" / Pass: 123456788 / URL: http://192.168.4.1/
echo ============================================================================
pause
