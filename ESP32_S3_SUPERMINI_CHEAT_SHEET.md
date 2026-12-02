# ESP32-S3 Super Mini Cheat Sheet / Шпаргалка по ESP32-S3 Super Mini

> **Русский & English**  
> Полный справочник по настройке, типичным проблемам, режимам прошивки и аппаратным особенностям платы **ESP32-S3 Super Mini**.  
> Complete hardware, flashing, and troubleshooting reference for the **ESP32-S3 Super Mini** board.

---

## 🌐 Выбор языка / Language Navigation
* [🇷🇺 **Русская версия**](#-русская-версия)
* [🇬🇧 **English Version**](#-english-version)

---

# 🇷🇺 Русская версия

## 1. Аппаратные характеристики платы
* **Чип:** ESP32-S3 (QFN56, ревизия v0.2, 240 МГц, 2 ядра Xtensa LX7).
* **Flash-память:** 4 МБ встроенная (XMC).
* **PSRAM:** 2 МБ встроенная (AP_3v3, QSPI).
* **USB-интерфейс:** Native USB-Serial / JTAG встроен напрямую в чип (`VID: 303A`, `PID: 1001`). Внешнего чипа UART (CH340/CP2102) на плате **нет**.
* **Встроенный светодиод:** `GPIO 47` (синий, активный HIGH).
* **Кнопки:**
  * `B` / `0` — **BOOT** (`GPIO 0`).
  * `R` — **RESET** (`CHIP_PU` / `EN`).

## 2. Главные проблемы и решения

### Проблема №1: «Пилик-пилик» Windows (вечный цикл переподключения USB)
* **Симптом:** Каждые 1.5–3 секунды Windows издаёт звук подключения и отключения USB.
* **Причина:** Во Flash нет валидной прошивки или выставлен неверный режим Flash (`QIO`). ROM-загрузчик циклически перезагружается по сторожевому таймеру `TG0WDT_SYS_RST`.
* **Экстренная остановка цикла (вход в Download Mode):**
  1. Зажмите кнопку **BOOT** (`0`).
  2. Не отпуская `BOOT`, кратковременно нажмите **RESET** (`R`).
  3. Отпустите **BOOT** — COM-порт зафиксируется стабильно.

### Проблема №2: Зависание после прошивки (`ets_loader.c 78`)
* **Причина:** Встроенная память 4 МБ XMC требует режим **`DIO`**.
* **Решение:** Всегда выставляйте **Flash Mode: `DIO 80MHz`** (`FlashMode=dio`). При `QIO` плата не загрузится.

### Проблема №3: Прошивка требует каждый раз зажимать BOOT
* **Решение:**
  1. В `platform.txt` ядра ESP32 используйте флаг сброса `--before usb_reset`.
  2. В настройках платы обязательно включите **`USB CDC On Boot: Enabled`** (`CDCOnBoot=cdc`).

## 3. Эталонные настройки в Arduino IDE / CLI

| Параметр | Значение | Примечание |
| :--- | :--- | :--- |
| **Board** | `ESP32S3 Dev Module` | Базовый профиль |
| **Port** | `COM11` (или текущий) | `USB JTAG/serial debug unit` |
| **USB CDC On Boot** | **`Enabled`** | Обязательно для Serial и авто-сброса |
| **Flash Mode** | **`DIO 80MHz`** | Обязательно! В QIO падает в panic |
| **Flash Size** | **`4MB (32Mb)`** | Встроенная Flash XMC |
| **Partition Scheme** | `Default 4MB with spiffs` | 1.2MB APP + 1.5MB LittleFS/SPIFFS |
| **PSRAM** | **`QSPI PSRAM`** | Обязательно для буферов RGB888 |
| **CPU Frequency** | `240MHz (WiFi)` | Штатная частота |

## 4. Прошивка готового бинарника через `esptool`
```powershell
python -m esptool --chip esp32s3 --port COM11 --before usb-reset --after hard-reset write-flash -z --flash-mode dio --flash-freq 80m --flash-size 4MB 0x0 matrix_full_4MB.bin
```

---

# 🇬🇧 English Version

## 1. Hardware Specifications
* **SoC:** ESP32-S3 (QFN56, rev v0.2, 240 MHz dual-core Xtensa LX7).
* **Flash:** 4 MB embedded (XMC).
* **PSRAM:** 2 MB embedded (AP_3v3, QSPI).
* **USB Interface:** Native USB-Serial / JTAG (`VID: 303A`, `PID: 1001`) — no external CH340/CP2102 bridge.
* **Onboard LED:** `GPIO 47` (blue, active HIGH).
* **Buttons:** `B` / `0` = **BOOT** (`GPIO 0`), `R` = **RESET** (`CHIP_PU` / `EN`).

## 2. Common Traps & Fixes

### Issue #1: Continuous Windows USB Connect/Disconnect Loop
* **Symptom:** USB chimes every 1.5–3 seconds.
* **Cause:** Empty/corrupt flash or wrong flash mode (`QIO`), causing `TG0WDT_SYS_RST` watchdog reboot loops.
* **Recovery (Enter Download Mode):**
  1. Hold **BOOT** (`0`).
  2. Tap **RESET** (`R`) while still holding **BOOT**.
  3. Release **BOOT** — the COM port will remain stable for flashing.

### Issue #2: Boot Crash (`ets_loader.c 78`)
* **Cause:** The embedded 4 MB XMC flash chip requires **Dual I/O (`DIO`)**.
* **Fix:** Always compile/flash with **Flash Mode: `DIO 80MHz`** (`FlashMode=dio`). Never use `QIO`.

### Issue #3: Manual BOOT Button Required Every Flash
* **Fix:**
  1. Use `--before usb_reset` in ESP32 core `platform.txt`.
  2. Always compile with **`USB CDC On Boot: Enabled`** (`CDCOnBoot=cdc`).

## 3. Reference Arduino IDE / CLI Board Settings

| Setting | Value | Notes |
| :--- | :--- | :--- |
| **Board** | `ESP32S3 Dev Module` | Base profile |
| **Port** | `COM11` (or active port) | `USB JTAG/serial debug unit` |
| **USB CDC On Boot** | **`Enabled`** | Mandatory for Serial & auto-reset |
| **Flash Mode** | **`DIO 80MHz`** | Mandatory! QIO causes panic |
| **Flash Size** | **`4MB (32Mb)`** | Embedded XMC Flash |
| **Partition Scheme** | `Default 4MB with spiffs` | 1.2MB APP + 1.5MB LittleFS/SPIFFS |
| **PSRAM** | **`QSPI PSRAM`** | Mandatory for RGB888 framebuffers |
| **CPU Frequency** | `240MHz (WiFi)` | Standard clock |

## 4. Flashing Prebuilt Binary with `esptool`
```powershell
python -m esptool --chip esp32s3 --port COM11 --before usb-reset --after hard-reset write-flash -z --flash-mode dio --flash-freq 80m --flash-size 4MB 0x0 matrix_full_4MB.bin
```
