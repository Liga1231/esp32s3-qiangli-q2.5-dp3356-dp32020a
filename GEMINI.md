# ESP32-S3 Super Mini Project Context / Контекст проекта ESP32-S3 Super Mini

> **English & Русский**

## 🇬🇧 English
This repository hosts the final unified firmware and Android companion app for dual **Qiangli Q2.5 Pro (128×128)** LED matrices driven by **ESP32-S3 Super Mini** (`DP3356` + `DP32020A`).

### Key Hardware & Build Facts
- **Board:** ESP32-S3 Super Mini (4MB Flash XMC, 2MB PSRAM QSPI, Native USB CDC/JTAG on COM11).
- **LED:** GPIO 47.
- **Flash Mode:** MUST be **DIO 80MHz** (`FlashMode=dio`). Never use QIO (causes `ets_loader.c 78` panic).
- **USB CDC on Boot:** MUST be **Enabled** (`CDCOnBoot=cdc`).
- **PSRAM:** MUST be **Enabled** (`PSRAM=enabled`, QSPI).
- **Upload Reset:** Configured to `--before usb_reset` for hands-free automatic flashing.
- **Firmware:** [matrix_128x128_TrueColor_Brightness_Studio/matrix_128x128_TrueColor_Brightness_Studio.ino](matrix_128x128_TrueColor_Brightness_Studio/matrix_128x128_TrueColor_Brightness_Studio.ino) (16-bit LCD_CAM + Ping-Pong GDMA, 72.16 Hz Pure-Glow 1:1, AP+STA Wi-Fi).
- **Android App:** [android/](android/README.md) (`Matrix Studio v1.7.6`, `minSdk=34`, `targetSdk=37`).
- **Full Guide:** [ESP32_S3_SUPERMINI_CHEAT_SHEET.md](ESP32_S3_SUPERMINI_CHEAT_SHEET.md).

---

## 🇷🇺 Русский
Репозиторий содержит финальную прошивку и Android-приложение для двухкаскадной LED-матрицы **Qiangli Q2.5 Pro (128×128)** на контроллере **ESP32-S3 Super Mini** (`DP3356` + `DP32020A`).

### Ключевые аппаратные параметры и правила сборки
- **Плата:** ESP32-S3 Super Mini (4MB Flash XMC, 2MB QSPI PSRAM, встроенный USB CDC/JTAG на COM11).
- **Светодиод:** GPIO 47.
- **Flash Mode:** ОБЯЗАТЕЛЬНО **DIO 80MHz** (`FlashMode=dio`). Никогда не используйте QIO (ошибка `ets_loader.c 78`).
- **USB CDC on Boot:** ОБЯЗАТЕЛЬНО **Enabled** (`CDCOnBoot=cdc`).
- **PSRAM:** ОБЯЗАТЕЛЬНО **Enabled** (`PSRAM=enabled`, QSPI).
- **Сброс при прошивке:** `--before usb_reset` для автоматической прошивки без нажатия BOOT.
- **Прошивка:** [matrix_128x128_TrueColor_Brightness_Studio/matrix_128x128_TrueColor_Brightness_Studio.ino](matrix_128x128_TrueColor_Brightness_Studio/matrix_128x128_TrueColor_Brightness_Studio.ino) (16-бит LCD_CAM + Ping-Pong GDMA, 72.16 Гц Pure-Glow 1:1, AP+STA Wi-Fi).
- **Android-приложение:** [android/](android/README.md) (`Matrix Studio v1.7.6`, `minSdk=34`, `targetSdk=37`).
- **Подробная шпаргалка:** [ESP32_S3_SUPERMINI_CHEAT_SHEET.md](ESP32_S3_SUPERMINI_CHEAT_SHEET.md).
