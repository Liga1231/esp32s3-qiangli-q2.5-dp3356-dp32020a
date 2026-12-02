# ESP32-S3 TrueColor & Pure-Glow Studio Firmware (Dual 128×128 Matrix @ 72.16 Hz)

[![Firmware](https://img.shields.io/badge/Firmware-v3.1.0%20Pure--Glow%2072.16Hz-blueviolet.svg)]()
[![Hardware](https://img.shields.io/badge/SoC-ESP32--S3%20Super%20Mini-blue.svg)]()
[![Display](https://img.shields.io/badge/Matrix-128x128%20(Qiangli%20Q2.5%20Pro)-green.svg)]()

> **Русский & English**  
> Финальная прошивка для двух панелей **Qiangli Q2.5 Pro** ($128 \times 128$) на базе **DP3356** (14-bit S-PWM) и **DP32020A** для **ESP32-S3 Super Mini**.  
> Final firmware for dual **Qiangli Q2.5 Pro** ($128 \times 128$) LED matrix driven by **DP3356** (14-bit S-PWM) and **DP32020A** row switches on **ESP32-S3 Super Mini**.

---

## 🌐 Выбор языка / Language Navigation
* [🇷🇺 **Русская версия (Russian Version)**](#-русская-версия)
* [🇬🇧 **English Version**](#-english-version)

---

# 🇷🇺 Русская версия

## 🌟 Ключевые особенности прошивки

### 1. Аппаратный 16-битный конвейер (`LCD_CAM + Ping-Pong GDMA`)
- **Шина данных:** 16-битный параллельный интерфейс `LCD_CAM i80` (`lcd_2byte_en = 1`) на частоте **20.000 МГц** (`PLL160M / 8`).
- **Синхронизация управления:** В одном 16-битном слове DMA одновременно формируются сигналы `R1..B2` (биты `0..5`), `LAT` (бит `6`), `OE` (бит `7`), `DCK/A` (бит `8`) и `DIN/C` (бит `9`).
- **Режим по умолчанию — Pure-Glow 1:1 (`72.16 Гц`, `P = 8`):** 1 проход сдвига + 7 чистых проходов свечения Pure-Glow (`dwell = 520` тактов, `REG11 = 0x1180`) со строгой блокировкой 1:1 между `OE` и шагом строк `DP32020A`.
- **Ping-Pong GDMA:** 1 прерывание на переключение банка строки — нулевой джиттер даже при активном Wi-Fi.
- **Глубина цвета и оптика:** **14-бит S-PWM (16 384 градаций на канал)** с таблицей **Gamma 2.4**, полным раскрытием ШИМ (`REG04 = 0x04FF`, `REG06 = 0x0640` GCLK $\times 1$) и током `REG08 = 0x08FF` (200%).

### 2. Wi-Fi SoftAP, AP+STA и Web Studio
- **Точка доступа по умолчанию:** SSID `matrix 128x128`, пароль `123456788`, адрес `http://192.168.4.1/`.
- **Подключение к домашнему роутеру (AP+STA):**
  - В Android-приложении **Matrix Studio**: *Wi-Fi → «Настроить сеть матрицы»* (или HTTP-запрос `POST /wifi`).
  - После подключения к домашней сети 2.4 ГГц точка доступа работает ещё **60 секунд**, затем отключается для снижения нагрева чипа.
  - При потере связи с роутером AP включается автоматически. Также можно включить AP на 120 с командой `x` в Serial.
- **HTTP API:**
  - `GET /` — встроенный GZIP-интерфейс Web Studio (с заголовками `no-cache`).
  - `GET /status` — JSON-статус (`ok`, `configured`, `connected`, `connecting`, `failed`, `ssid`, `ip`, `ap_ip`, `rssi`).
  - `POST /wifi` (`application/x-www-form-urlencoded`: `ssid`, `pass`) — сохранить и подключить домашнюю сеть.
  - `POST /wifi/clear` — очистить сохранённые данные Wi-Fi и вернуть точку доступа.
- **Бинарный протокол WebSocket (`/ws`):**
  - `0x01` `[0x01, x, y, r, g, b]` — обновление одного пикселя (6 байт).
  - `0x02` `[0x02, 128, 128, 16384B]` — совместимый 1-битный кадр.
  - `0x03` `[0x03, mode_id]` — сохранение во Flash (LittleFS).
  - `0x05` `[0x05, 128, 128, 49152B]` — полный кадр 24-bit TrueColor RGB888 (49 155 байт).
  - `0x06` `[0x06, 5..100]` — глобальная аппаратная яркость экрана (5%–100%).
  - `0x07` `[0x07, 0|1]` — переключение режима `BASE` / `BOOST`.
- **Хранение в LittleFS:**
  - `/boot_rgb888.bin` (49 152 байта — единый эталонный 24-битный буфер), `/boot_bright.txt`, `/boot_mode.txt`, `/wifi_ssid.txt`, `/wifi_pass.txt`.
  - При записи во Flash DMA корректно ставится на паузу и затем синхронно перезапускается.

## 🔌 Распиновка (ESP32-S3 Super Mini)

| Сигнал матрицы | Пин ESP32-S3 | Назначение |
| :--- | :--- | :--- |
| **R1 / G1 / B1** | `GPIO 4` / `5` / `6` | Верхняя половина (биты `0..2`) |
| **R2 / G2 / B2** | `GPIO 7` / `15` / `16` | Нижняя половина (биты `3..5`) |
| **CLK (DCLK)** | `GPIO 41` | Такт шины `20.00 МГц` (`LCD_PCLK`) |
| **LAT (LE)** | `GPIO 40` | Защёлка DP3356 / VSYNC (бит `6`) |
| **OE** | `GPIO 2` | Запуск S-PWM (бит `7`) |
| **A (DCK)** | `GPIO 18` | Такт строк DP32020A и гашение (бит `8`) |
| **B (BK)** | `GPIO 8` | Постоянный `LOW` |
| **C (DIN)** | `GPIO 3` | Маркер строки 0 DP32020A (бит `9`) |
| **LED** | `GPIO 47` | Встроенный светодиод платы |

## 🛠️ Сборка и прошивка (Arduino CLI)

```powershell
# Компиляция
& "$env:LOCALAPPDATA\Programs\Arduino IDE\resources\app\lib\backend\resources\arduino-cli.exe" compile --fqbn esp32:esp32:esp32s3:CDCOnBoot=cdc,FlashMode=dio,PSRAM=enabled,FlashSize=4M .

# Прошивка на COM11
& "$env:LOCALAPPDATA\Programs\Arduino IDE\resources\app\lib\backend\resources\arduino-cli.exe" upload -p COM11 --fqbn esp32:esp32:esp32s3:CDCOnBoot=cdc,FlashMode=dio,PSRAM=enabled,FlashSize=4M .
```

> ⚠️ **Важно:** обязательно используйте `FlashMode=dio` и `CDCOnBoot=cdc`. Режим `QIO` вызывает циклическую ошибку `ets_loader.c 78`.

---

# 🇬🇧 English Version

## 🌟 Key Firmware Features

### 1. Hardware 16-Bit Pipeline (`LCD_CAM + Ping-Pong GDMA`)
- **Data Bus:** 16-bit parallel `LCD_CAM i80` (`lcd_2byte_en = 1`) clocked at **20.000 MHz** (`PLL160M / 8`).
- **Unified Signal Framing:** Each 16-bit DMA word synchronously outputs `R1..B2` (`bits 0..5`), `LAT` (`bit 6`), `OE` (`bit 7`), `DCK/A` (`bit 8`), and `DIN/C` (`bit 9`).
- **Default Scan — Pure-Glow 1:1 (`72.16 Hz`, `P = 8`):** 1 shift pass + 7 Pure-Glow 1:1 passes (`dwell = 520` clocks, `REG11 = 0x1180`) with strict 1:1 lock between `OE` and `DP32020A` row stepping.
- **Ping-Pong GDMA:** 1 IRQ per row bank-swap for zero-jitter refresh under Wi-Fi load.
- **Color & Optics:** **14-bit S-PWM (16,384 levels/channel)** with **Gamma 2.4** LUT, full PWM unrolling (`REG04 = 0x04FF`, `REG06 = 0x0640` GCLK $\times 1$), and 200% current DAC (`REG08 = 0x08FF`).

### 2. Wi-Fi SoftAP, AP+STA & Web Studio
- **Default Access Point:** SSID `matrix 128x128`, Password `123456788`, URL `http://192.168.4.1/`.
- **Home Router Provisioning (AP+STA):**
  - Use **Matrix Studio** Android app (*Wi-Fi → "Configure matrix network"*) or `POST /wifi`.
  - After connecting to a 2.4 GHz router, the AP remains open for **60 seconds**, then turns off automatically to minimize SoC heat.
  - If the STA link drops, the AP automatically re-enables. Send `x` over Serial to force-enable the AP for 120 s.
- **HTTP Endpoints:**
  - `GET /` — gzip-compressed Web Studio SPA (`no-cache`).
  - `GET /status` — JSON state (`ok`, `configured`, `connected`, `connecting`, `failed`, `ssid`, `ip`, `ap_ip`, `rssi`).
  - `POST /wifi` (`application/x-www-form-urlencoded`: `ssid`, `pass`) — save and connect to home Wi-Fi.
  - `POST /wifi/clear` — clear saved Wi-Fi credentials and re-enable AP.
- **WebSocket Binary Protocol (`/ws`):**
  - `0x01` `[0x01, x, y, r, g, b]` — single live pixel (6 bytes).
  - `0x02` `[0x02, 128, 128, 16384B]` — legacy 1-bit bitmap frame.
  - `0x03` `[0x03, mode_id]` — save state to LittleFS.
  - `0x05` `[0x05, 128, 128, 49152B]` — full 24-bit TrueColor RGB888 frame (49,155 bytes).
  - `0x06` `[0x06, 5..100]` — global hardware brightness slider (5%–100%).
  - `0x07` `[0x07, 0|1]` — toggle `BASE` vs `BOOST` mode.
- **LittleFS Persistence:**
  - `/boot_rgb888.bin` (49,152 B canonical RGB888 framebuffer), `/boot_bright.txt`, `/boot_mode.txt`, `/wifi_ssid.txt`, `/wifi_pass.txt`.
  - GDMA is cleanly paused during Flash writes and restored synchronously afterwards.

## 🔌 Hardware Pinout (ESP32-S3 Super Mini)

| Matrix Signal | ESP32-S3 Pin | Function |
| :--- | :--- | :--- |
| **R1 / G1 / B1** | `GPIO 4` / `5` / `6` | Top half RGB (`bits 0..2`) |
| **R2 / G2 / B2** | `GPIO 7` / `15` / `16` | Bottom half RGB (`bits 3..5`) |
| **CLK (DCLK)** | `GPIO 41` | `20.00 MHz` bus clock (`LCD_PCLK`) |
| **LAT (LE)** | `GPIO 40` | DP3356 latch / VSYNC (`bit 6`) |
| **OE** | `GPIO 2` | S-PWM trigger (`bit 7`) |
| **A (DCK)** | `GPIO 18` | DP32020A row clock & blanking (`bit 8`) |
| **B (BK)** | `GPIO 8` | Tied permanently `LOW` |
| **C (DIN)** | `GPIO 3` | DP32020A Row 0 marker (`bit 9`) |
| **LED** | `GPIO 47` | Onboard status LED |

## 🛠️ Build and Flash (Arduino CLI)

```powershell
# Compile
& "$env:LOCALAPPDATA\Programs\Arduino IDE\resources\app\lib\backend\resources\arduino-cli.exe" compile --fqbn esp32:esp32:esp32s3:CDCOnBoot=cdc,FlashMode=dio,PSRAM=enabled,FlashSize=4M .

# Upload to COM11
& "$env:LOCALAPPDATA\Programs\Arduino IDE\resources\app\lib\backend\resources\arduino-cli.exe" upload -p COM11 --fqbn esp32:esp32:esp32s3:CDCOnBoot=cdc,FlashMode=dio,PSRAM=enabled,FlashSize=4M .
```

> ⚠️ **Important:** Always use `FlashMode=dio` and `CDCOnBoot=cdc`. `QIO` causes an `ets_loader.c 78` panic loop on the XMC flash chip.
