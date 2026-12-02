# ESP32-S3 Qiangli Q2.5 Pro LED Matrix Studio (DP3356 + DP32020A)

[![Firmware](https://img.shields.io/badge/Firmware-v3.1.0%20Pure--Glow%2072.16Hz-blueviolet.svg)]()
[![Android](https://img.shields.io/badge/Android%20App-Matrix%20Studio%20v1.7.6%20(API%2034--37)-3DDC84.svg)]()
[![SoC](https://img.shields.io/badge/SoC-ESP32--S3%20Super%20Mini-blue.svg)](https://www.espressif.com/)
[![Panel](https://img.shields.io/badge/Panel-Qiangli%20Q2.5%20Pro%20(128x128)-green.svg)](https://www.qiangli.com/)
[![Driver](https://img.shields.io/badge/Driver-DP3356%2014--bit%20S--PWM-orange.svg)]()
[![Row Switch](https://img.shields.io/badge/Row%20Switch-DP32020A%20PMOS-red.svg)]()
[![AI-Developed](https://img.shields.io/badge/Code%20by-100%25%20Autonomous%20AI-purple.svg)]()

<p align="center">
  <img src="docs/panel_preview.jpg" width="800" alt="Dual-Panel Qiangli Q2.5 Pro (128x128) running on ESP32-S3 Super Mini" />
  <br>
  <em>Dual-Panel Qiangli Q2.5 Pro (128×128) driven by ESP32-S3 Super Mini via 16-bit LCD_CAM + Ping-Pong GDMA</em>
</p>

> **Русский & English**  
> Финальная единая версия проекта для двухкаскадной LED-матрицы **Qiangli Q2.5 Pro (128×128)** на драйверах **DP3356** (14-bit S-PWM) и **DP32020A** под управлением **ESP32-S3 Super Mini**: прошивка с 16-битным движком **LCD_CAM + GDMA (72.16 Гц Pure-Glow 1:1)**, полной выходной мощностью **4.6 А**, **AP+STA Wi-Fi** и нативным Android-приложением **Matrix Studio v1.7.6**.  
>
> Final unified release for the dual-panel **Qiangli Q2.5 Pro (128×128)** LED matrix driven by **DP3356** (14-bit S-PWM) and **DP32020A** row switches on **ESP32-S3 Super Mini**: **16-bit LCD_CAM + Ping-Pong GDMA (72.16 Hz Pure-Glow 1:1)** firmware, full **4.6 A** calibrated output, **AP+STA Wi-Fi** provisioning, embedded Web Studio, and native Android companion app **Matrix Studio v1.7.6**.

---

## 🌐 Выбор языка / Language Navigation

* 🇷🇺 **[Русская версия](#-русская-версия)**
  * [📦 Состав финального релиза и структура репозитория](#-состав-финального-релиза-и-структура-репозитория)
  * [📡 Быстрый старт: Wi-Fi, Web Studio и домашняя сеть (AP+STA)](#-быстрый-старт-wi-fi-web-studio-и-домашняя-сеть-apsta)
  * [📱 Android-приложение Matrix Studio v1.7.6](#-android-приложение-matrix-studio-v176)
  * [🌟 Ключевые возможности прошивки v3.1 Pure-Glow](#-ключевые-возможности-прошивки-v31-pure-glow)
  * [🔌 Распиновка HUB75 ➔ ESP32-S3 Super Mini](#-распиновка-hub75--esp32-s3-super-mini)
  * [🛠️ Масштабирование (1, 2 или 4 панели)](#️-масштабирование-1-2-или-4-панели)
  * [⚙️ Прошивка из исходников и готовых бинарников](#️-прошивка-из-исходников-и-готовых-бинарников)
  * [⌨️ Команды отладки в Serial Monitor](#️-команды-отладки-в-serial-monitor)
* 🇬🇧 **[English Version](#-english-version)**
  * [📦 Release Contents & Repository Structure](#-release-contents--repository-structure)
  * [📡 Quick Start: Wi-Fi, Web Studio & Home Router (AP+STA)](#-quick-start-wi-fi-web-studio--home-router-apsta)
  * [📱 Android App: Matrix Studio v1.7.6](#-android-app-matrix-studio-v176)
  * [🌟 Key Features of Firmware v3.1 Pure-Glow](#-key-features-of-firmware-v31-pure-glow)
  * [🔌 HUB75 ➔ ESP32-S3 Super Mini Pinout](#-hub75--esp32-s3-super-mini-pinout)
  * [🛠️ Scaling to 1, 2, or 4 Panels](#️-scaling-to-1-2-or-4-panels)
  * [⚙️ Building & Flashing (Source or Prebuilt Binaries)](#️-building--flashing-source-or-prebuilt-binaries)
  * [⌨️ Serial Console Commands](#️-serial-console-commands)
* 📚 **[Дополнительная документация / Additional Documentation](#-дополнительная-документация--additional-documentation)**

---

# 🇷🇺 Русская версия

## 📦 Состав финального релиза и структура репозитория

Все устаревшие промежуточные версии прошивок и старые сборки APK удалены. В репозитории и разделе **GitHub Releases** оставлена только актуальная финальная версия:

```text
esp32s3-qiangli-q2.5-dp3356-dp32020a/
├── matrix_128x128_TrueColor_Brightness_Studio/  # Финальная прошивка ESP32-S3 (72.16 Гц Pure-Glow, AP+STA, Web Studio)
│   ├── matrix_128x128_TrueColor_Brightness_Studio.ino
│   ├── web_page_data.h                          # Встроенный GZIP SPA-интерфейс
│   ├── web_ui_preview.html                      # Исходник веб-интерфейса
│   ├── matrix128x128_data.h                     # Стартовый арт по умолчанию
│   ├── README.md                                # Подробная инструкция прошивки (RU/EN)
│   └── FULL_PROJECT_REPORT_77HZ_TRUECOLOR.md    # Инженерный отчёт по исследованию DP3356
├── android/                                     # Исходный код Android-приложения Matrix Studio v1.7.6 (minSdk 34 / targetSdk 37)
│   └── README.md                                # Инструкция по сборке и архитектуре Android (RU/EN)
├── compile_and_flash.bat                        # Скрипт компиляции и прошивки в 1 клик (COM11 / выбор порта)
├── HARDWARE_ARCHITECTURE_AND_PROTOCOL_GUIDE.md  # Спецификация шины DP3356 / DP32020A / LCD_CAM (EN/RU)
├── ESP32_S3_SUPERMINI_CHEAT_SHEET.md            # Шпаргалка по ESP32-S3 Super Mini (RU/EN)
└── docs/panel_preview.jpg                       # Фото работающей матрицы 128×128
```

В разделе **GitHub Releases** доступны готовые файлы для установки без компиляции:
* **`MatrixStudio-1.7.6-debug.apk`** — финальное Android-приложение (Android 14–17, API 34–37).
* **`matrix_full_4MB.bin`** — объединённый 4 МБ образ для прошивки по адресу `0x0` через `esptool` или ESP Flash Download Tool.
* **`matrix_128x128_TrueColor_Brightness_Studio.ino.bin`**, **`.bootloader.bin`**, **`.partitions.bin`** — раздельные бинарные образы сборки.
* **`matrix_128x128_TrueColor_Brightness_Studio_firmware.zip`** — архив с полным исходным кодом прошивки матрицы.

---

## 📡 Быстрый старт: Wi-Fi, Web Studio и домашняя сеть (AP+STA)

1. При включении платы поднимается собственная точка доступа Wi-Fi:
   * **SSID:** `matrix 128x128`
   * **Пароль:** `123456788`
   * **Адрес Web Studio:** `http://192.168.4.1/`
2. **Подключение к домашнему роутеру (AP+STA):**
   * В Android-приложении откройте **Wi-Fi → «Настроить сеть матрицы»** (или отправьте `POST /wifi` с параметрами `ssid` и `pass` на 2.4 ГГц сеть).
   * Матрица сохранит данные в LittleFS (`/wifi_ssid.txt`, `/wifi_pass.txt`) и подключится к роутеру.
   * После успешного подключения точка доступа `matrix 128x128` остаётся активной **60 секунд** (чтобы приложение успело получить LAN IP), а затем автоматически отключается для снижения нагрева ESP32-S3.
   * Если домашняя сеть пропадёт, точка доступа включится снова. Также её можно принудительно включить на 120 секунд командой **`x`** в Serial Monitor.
3. **Энергонезависимое сохранение (LittleFS):**
   * Кнопка **«💾 Сохранить»** (WebSocket `0x03`) сохраняет текущий 24-битный RGB888-кадр (`/boot_rgb888.bin`), режим редактора (`/boot_mode.txt`) и яркость (`/boot_bright.txt`) во Flash-память с паузой DMA для безопасной записи.

---

## 📱 Android-приложение Matrix Studio v1.7.6

Нативное приложение под **Android 14–17 (`minSdk = 34`, `targetSdk = 37`)** для управления матрицей без браузерной рутины:
* **Умная проверка связи и диагностика** по `192.168.4.1` или LAN-адресу матрицы (с поддержкой разрешения `ACCESS_LOCAL_NETWORK` для Android 16–17 и копированием отчёта).
* **Локальная библиотека изображений** (PNG, JPG, WebP, GIF, BMP до 20 МБ): автоматический EXIF-поворот, вписывание в $128 \times 128$, улучшение резкости/насыщенности под LED и отправка в 1 нажатие по WebSocket `0x05` (с очередью до 12 кадров).
* **Мастер настройки Wi-Fi матрицы (AP+STA):** опрос `GET /status`, отправка учётных данных через `POST /wifi`, добавление выданного LAN IP в список устройств.
* **Встроенная полноэкранная Web Studio:** открывает штатный интерфейс матрицы внутри приложения с перехватом отправляемых кадров и сохранением их в библиотеку телефона.

Подробнее: [android/README.md](android/README.md).

---

## 🌟 Ключевые возможности прошивки v3.1 Pure-Glow

1. **16-битный аппаратный конвейер `LCD_CAM + Ping-Pong GDMA` (20.00 МГц):**
   * В отличие от старых 8-битных версий, 16-битная параллельная шина `i80` (`lcd_2byte_en = 1`) синхронно управляет сразу **всеми** сигналами: `R1/G1/B1/R2/G2/B2` (биты `0..5`), `LAT` (бит `6`), `OE` (бит `7`), `DCK/A` (бит `8`) и `DIN/C` (бит `9`).
   * Используется Ping-Pong рефилл DMA-банков (`1` прерывание на строку), полностью исключающий джиттер под нагрузкой Wi-Fi.
2. **Режим Pure-Glow 1:1 по умолчанию (`72.16 Гц`, `P = 8`):**
   * На каждый кадр выполняется **1 цикл сдвига данных + 7 чистых проходов Pure-Glow 1:1** (`dwell = 520` тактов, `REG11 = 0x1180`) со строгой блокировкой 1:1 между `OE` и сдвигом строк `DP32020A`.
   * Режим откалиброван с нулевым мерцанием для глаза и камеры; при необходимости в Serial можно переключиться на **76.85 Гц (`2`)** или **101.7 Гц (`1`)**.
3. **Максимальная оптика DP3356 (4.6 А) + Live Яркость (5%–100%):**
   * `REG04 = 0x04FF` (окно ШИМ 255), `REG06 = 0x0640` (PLL GCLK $\times 1$), `REG08 = 0x08FF` (200% тока).
   * Ползунок **«Яркость экрана» (5%–100%)** (WebSocket `0x06`) мгновенно пересчитывает 14-битную таблицу **Gamma 2.4**; лишняя кнопка `Boost` убрана из Web UI (полная мощность `scale = 1.00` / ~4.6 А доступна сразу, при необходимости в прошивке сохранён WebSocket `0x07`).
   * Единый 24-битный буфер RGB888 в PSRAM (`49 152` байта).
4. **3 режима редактора в Web Studio:**
   * **Рисование:** перо, кисть 1–12 px, ластик, заливка, пипетка, отражение, очистка.
   * **Текст:** автоперенос, выравнивание, обводка, выбор шрифта и цвета.
   * **Изображение:** TrueColor 14-бит S-PWM, Floyd-Steinberg HD, Bayer 2×2 / 4×4, 8-Color, яркость, контраст, гамма `0.40–2.60`, насыщенность, резкость `3×3`, уровень чёрного, баланс белого и Live Sync.

---

## 🔌 Распиновка HUB75 ➔ ESP32-S3 Super Mini

| Пин HUB75 | Сигнал | Назначение | Пин ESP32-S3 | Примечание |
| :---: | :---: | :--- | :---: | :--- |
| **Pin 1** | **R1** | Красный (верх) | **GPIO 4** | Бит 0 LCD_CAM |
| **Pin 2** | **G1** | Зелёный (верх) | **GPIO 5** | Бит 1 LCD_CAM |
| **Pin 3** | **B1** | Синий (верх) | **GPIO 6** | Бит 2 LCD_CAM |
| **Pin 4** | **GND** | Земля | **GND** | Общая земля с БП 5V |
| **Pin 5** | **R2** | Красный (низ) | **GPIO 7** | Бит 3 LCD_CAM |
| **Pin 6** | **G2** | Зелёный (низ) | **GPIO 15** | Бит 4 LCD_CAM |
| **Pin 7** | **B2** | Синий (низ) | **GPIO 16** | Бит 5 LCD_CAM |
| **Pin 8** | **GND** | Земля | **GND** | На плате Qiangli залито на GND! |
| **Pin 9** | **A** | DP32020A **DCK** (такт строк + гашение) | **GPIO 18** | Бит 8 LCD_CAM |
| **Pin 10** | **B** | DP32020A **BK/RCK** | **GPIO 8** | Постоянный LOW |
| **Pin 11** | **C** | DP32020A **DIN** (маркер строки 0) | **GPIO 3** | Бит 9 LCD_CAM |
| **Pin 12** | **GND** | Земля | **GND** | На плате Qiangli залито на GND! |
| **Pin 13** | **CLK** | DP3356 **DCLK** (20.00 МГц) | **GPIO 41** | LCD_PCLK |
| **Pin 14** | **LAT** | DP3356 **LE** (защёлка / VSYNC) | **GPIO 40** | Бит 6 LCD_CAM |
| **Pin 15** | **OE** | DP3356 **ROW** (запуск S-PWM) | **GPIO 2** | Бит 7 LCD_CAM |
| **Pin 16** | **GND** | Земля | **GND** | Общая земля с БП 5V |

> ⚠️ **КРИТИЧЕСКИ ВАЖНО:**
> 1. **GPIO 42 (MTMS)** — системный strapping-пин ESP32-S3, а на платах Qiangli Q2.5 Pro пины 8 и 12 разъёма HUB75 физически замкнуты на `GND`. **Никогда не подключайте GPIO 42 к матрице!**
> 2. **Flash Mode:** на ESP32-S3 Super Mini стоит Flash XMC — **обязательно выбирайте `DIO 80MHz`** (при `QIO` плата падает в `ets_loader.c 78`).

---

## 🛠️ Масштабирование (1, 2 или 4 панели)

По умолчанию 16-битный DMA-движок в `matrix_128x128_TrueColor_Brightness_Studio.ino` настроен под **2 панели (`128×128`)**:
* **2 панели (`128×128`, по умолчанию):** `MATRIX_WIDTH = 128`, `MATRIX_HEIGHT = 128`, `CHAINED_CHIPS = 16`, `BANK_CLKS = 4096` (Панель 1 сверху ➔ выход во вход Панели 2 снизу).
* **1 панель (`128×64`):** `MATRIX_WIDTH = 128`, `MATRIX_HEIGHT = 64`, `CHAINED_CHIPS = 8` (2048 тактов сдвига на строку; требуется также обновить `BANK_CLKS = 2048`, `s_shift_buf`, `pack_dma_line()` и маппинг `ch = x / 16`).
* **4 панели (`256×128`):** `MATRIX_WIDTH = 256`, `MATRIX_HEIGHT = 128`, `CHAINED_CHIPS = 32` (8192 такта сдвига на строку; требуется обновить `BANK_CLKS = 8192`, буферы DMA и БП 5V 40–60A с отдельным питанием на каждую панель).

---

## ⚙️ Прошивка из исходников и готовых бинарников

### Вариант 1: Быстрая прошивка из исходников (`compile_and_flash.bat`)
Запустите [compile_and_flash.bat](compile_and_flash.bat) — скрипт скомпилирует скетч через `arduino-cli` с нужными флагами и прошьёт плату по выбранному COM-порту (по умолчанию `COM11`).

### Вариант 2: Arduino IDE / Arduino CLI вручную
* **Board:** `ESP32S3 Dev Module` (`esp32:esp32:esp32s3`)
* **USB CDC On Boot:** `Enabled` (`CDCOnBoot=cdc`)
* **Flash Mode:** `DIO 80MHz` (`FlashMode=dio`) — *обязательно!*
* **Flash Size:** `4MB (32Mb)` (`FlashSize=4M`)
* **Partition Scheme:** `Default 4MB with spiffs`
* **PSRAM:** `QSPI PSRAM` (`PSRAM=enabled`)

```powershell
& "$env:LOCALAPPDATA\Programs\Arduino IDE\resources\app\lib\backend\resources\arduino-cli.exe" compile --fqbn esp32:esp32:esp32s3:CDCOnBoot=cdc,FlashMode=dio,PSRAM=enabled,FlashSize=4M "matrix_128x128_TrueColor_Brightness_Studio"
& "$env:LOCALAPPDATA\Programs\Arduino IDE\resources\app\lib\backend\resources\arduino-cli.exe" upload -p COM11 --fqbn esp32:esp32:esp32s3:CDCOnBoot=cdc,FlashMode=dio,PSRAM=enabled,FlashSize=4M "matrix_128x128_TrueColor_Brightness_Studio"
```

### Вариант 3: Прошивка готового `matrix_full_4MB.bin` из GitHub Releases (без IDE)
```powershell
python -m esptool --chip esp32s3 --port COM11 --before usb-reset --after hard-reset write-flash -z --flash-mode dio --flash-freq 80m --flash-size 4MB 0x0 matrix_full_4MB.bin
```

---

## ⌨️ Команды отладки в Serial Monitor

Скорость: `115200 baud`.
* `1` — режим `101.7 Hz` (`P=1`, `dwell=2012`)
* `2` — режим `76.85 Hz` (`P=1`, `dwell=4000`)
* `0` / `3..8` — режим Pure-Glow 1:1 (`P=2..8`, по умолчанию `P=8` / `72.16 Hz`)
* `9` — циклическое переключение `dwell` (`680 / 900 / 520`)
* `r` / `n` — включить/выключить `REG11 = 0x1180` (High-Efficiency S-PWM Boost)
* `b` — переключить режим Boost / Base; `[` / `]` — подстройка базового масштаба
* `w` — заливка чисто белым; `a` — арт по умолчанию; `t` — градиенты RGBW; `c` — тест геометрии `1px`; `g` — сетка яркости `4×4`
* `x` — принудительно включить Wi-Fi точку доступа AP на 120 секунд
* `?` или `h` — справка по командам

---
---

# 🇬🇧 English Version

## 📦 Release Contents & Repository Structure

All legacy firmware trials and intermediate APK builds have been removed. Only the final production codebase remains in the repository and **GitHub Releases**:

```text
esp32s3-qiangli-q2.5-dp3356-dp32020a/
├── matrix_128x128_TrueColor_Brightness_Studio/  # Final ESP32-S3 Firmware (72.16 Hz Pure-Glow, AP+STA, Web Studio)
│   ├── matrix_128x128_TrueColor_Brightness_Studio.ino
│   ├── web_page_data.h                          # Embedded GZIP SPA web app
│   ├── web_ui_preview.html                      # Web UI source HTML/CSS/JS
│   ├── matrix128x128_data.h                     # Default boot artwork
│   ├── README.md                                # Detailed firmware guide (RU/EN)
│   └── FULL_PROJECT_REPORT_77HZ_TRUECOLOR.md    # DP3356 hardware research report
├── android/                                     # Matrix Studio v1.7.6 Android app source (minSdk 34 / targetSdk 37)
│   └── README.md                                # Android app architecture & build guide (RU/EN)
├── compile_and_flash.bat                        # 1-click compile & flash batch helper
├── HARDWARE_ARCHITECTURE_AND_PROTOCOL_GUIDE.md  # DP3356 / DP32020A / LCD_CAM protocol spec (EN/RU)
├── ESP32_S3_SUPERMINI_CHEAT_SHEET.md            # ESP32-S3 Super Mini hardware cheat sheet (RU/EN)
└── docs/panel_preview.jpg                       # Live 128×128 dual-panel photo
```

Pre-built artifacts attached to **GitHub Releases**:
* **`MatrixStudio-1.7.6-debug.apk`** — Final Android companion app (Android 14–17, API 34–37).
* **`matrix_full_4MB.bin`** — Merged 4MB flash image (flash directly at `0x0` via `esptool`).
* **`matrix_128x128_TrueColor_Brightness_Studio.ino.bin`**, **`.bootloader.bin`**, **`.partitions.bin`** — Individual build images.
* **`matrix_128x128_TrueColor_Brightness_Studio_firmware.zip`** — Archive of the complete matrix firmware source code.

---

## 📡 Quick Start: Wi-Fi, Web Studio & Home Router (AP+STA)

1. On power-up, the ESP32-S3 starts its Wi-Fi Access Point:
   * **SSID:** `matrix 128x128`
   * **Password:** `123456788`
   * **Web Studio URL:** `http://192.168.4.1/`
2. **Connecting to Your Home Router (AP+STA):**
   * In the Android app, open **Wi-Fi → "Configure matrix network"** (or send `POST /wifi` with `ssid` and `pass` for a 2.4 GHz network).
   * Credentials are persisted in LittleFS (`/wifi_ssid.txt`, `/wifi_pass.txt`).
   * After connecting to the router, the AP stays open for **60 seconds** (so the app can discover the LAN IP) and then turns off automatically to keep the ESP32-S3 cool.
   * If the home Wi-Fi drops, the AP automatically comes back. You can also force-enable the AP for 120 s anytime by sending **`x`** over Serial.
3. **Non-Volatile Persistence (LittleFS):**
   * Pressing **«💾 Save»** (WebSocket `0x03`) safely pauses GDMA during SPI Flash writes and saves `/boot_rgb888.bin` (49,152 B), `/boot_mode.txt`, and `/boot_bright.txt`.

---

## 📱 Android App: Matrix Studio v1.7.6

Native companion app for **Android 14–17 (`minSdk = 34`, `targetSdk = 37`)**:
* **Connection Probe & Diagnostics:** Checks `192.168.4.1` or any saved LAN IP, handles Android 16–17 `ACCESS_LOCAL_NETWORK` permission, and exports copyable diagnostic reports.
* **Local Image Library:** Supports PNG, JPG, WebP, GIF, BMP (up to 20 MB), automatic EXIF orientation, 128×128 letterboxing, LED sharpness/saturation tuning, and 1-tap WebSocket `0x05` push (up to 12-frame queue).
* **AP+STA Wi-Fi Provisioning Wizard:** Polls `GET /status`, posts credentials to `POST /wifi`, and saves the assigned LAN IP as a device entry.
* **Embedded Fullscreen Web Studio:** Hosts the onboard Web UI inside the app and hooks outgoing frames so creations can be saved directly to the phone library.

See [android/README.md](android/README.md) for full details.

---

## 🌟 Key Features of Firmware v3.1 Pure-Glow

1. **16-Bit `LCD_CAM + Ping-Pong GDMA` Engine (20.00 MHz):**
   * Drives **all** display signals synchronously from a single 16-bit parallel `i80` bus (`lcd_2byte_en = 1`): `R1/G1/B1/R2/G2/B2` (`bits 0..5`), `LAT` (`bit 6`), `OE` (`bit 7`), `DCK/A` (`bit 8`), and `DIN/C` (`bit 9`).
   * Uses Ping-Pong DMA bank refilling (`1` IRQ per row swap) for zero-jitter refresh even under heavy Wi-Fi traffic.
2. **Pure-Glow 1:1 Default Scan (`72.16 Hz`, `P = 8`):**
   * Executes **1 shift pass + 7 Pure-Glow 1:1 passes** (`dwell = 520` clocks, `REG11 = 0x1180`) with strict 1:1 lock between `OE` and `DP32020A` row stepping.
   * Serial console also supports switching to **76.85 Hz (`2`)** or **101.7 Hz (`1`)** on the fly.
3. **Peak DP3356 Optical Output (4.6 A) + Live Brightness (5%–100%):**
   * `REG04 = 0x04FF` (255 PWM window), `REG06 = 0x0640` (GCLK PLL $\times 1$), `REG08 = 0x08FF` (200% analog current DAC).
   * Global **Screen Brightness (5%–100%)** slider (WebSocket `0x06`) dynamically recomputes the 14-bit **Gamma 2.4** LUT from full `scale = 1.00` (~4.6 A) peak output (the redundant `Boost` button was removed from the Web UI; opcode `0x07` remains in firmware for compatibility).
   * Single-source-of-truth 24-bit RGB888 framebuffer in PSRAM (`49,152` bytes).
4. **3 Web Studio Modes:**
   * **Draw:** 1px pen, 1–12 px brush, eraser, flood fill, eyedropper, mirror, clear.
   * **Text:** Word wrap, alignment, outline, font & color controls.
   * **Image:** 14-bit TrueColor, Floyd-Steinberg HD, Bayer 2×2 / 4×4, 8-Color, brightness, contrast, gamma `0.40–2.60`, saturation, `3×3` sharpness, black level, color temperature, and Live Sync preview.

---

## 🔌 HUB75 ➔ ESP32-S3 Super Mini Pinout

| HUB75 Pin | Signal | Function | ESP32-S3 GPIO | Notes |
| :---: | :---: | :--- | :---: | :--- |
| **Pin 1** | **R1** | Red (Top half) | **GPIO 4** | LCD_CAM Bit 0 |
| **Pin 2** | **G1** | Green (Top half) | **GPIO 5** | LCD_CAM Bit 1 |
| **Pin 3** | **B1** | Blue (Top half) | **GPIO 6** | LCD_CAM Bit 2 |
| **Pin 4** | **GND** | Ground | **GND** | Common ground with 5V PSU |
| **Pin 5** | **R2** | Red (Bottom half) | **GPIO 7** | LCD_CAM Bit 3 |
| **Pin 6** | **G2** | Green (Bottom half) | **GPIO 15** | LCD_CAM Bit 4 |
| **Pin 7** | **B2** | Blue (Bottom half) | **GPIO 16** | LCD_CAM Bit 5 |
| **Pin 8** | **GND** | Ground | **GND** | Connected to GND plane on Qiangli PCB! |
| **Pin 9** | **A** | DP32020A **DCK** (Row clock & blanking) | **GPIO 18** | LCD_CAM Bit 8 |
| **Pin 10** | **B** | DP32020A **BK/RCK** | **GPIO 8** | Constant LOW |
| **Pin 11** | **C** | DP32020A **DIN** (Row 0 marker) | **GPIO 3** | LCD_CAM Bit 9 |
| **Pin 12** | **GND** | Ground | **GND** | Connected to GND plane on Qiangli PCB! |
| **Pin 13** | **CLK** | DP3356 **DCLK** (20.00 MHz) | **GPIO 41** | LCD_PCLK |
| **Pin 14** | **LAT** | DP3356 **LE** (Latch / VSYNC) | **GPIO 40** | LCD_CAM Bit 6 |
| **Pin 15** | **OE** | DP3356 **ROW** (S-PWM trigger) | **GPIO 2** | LCD_CAM Bit 7 |
| **Pin 16** | **GND** | Ground | **GND** | Common ground with 5V PSU |

> ⚠️ **CRITICAL HARDWARE WARNINGS:**
> 1. **Never connect GPIO 42 (MTMS)** to the HUB75 connector — it is an ESP32-S3 strapping pin and Qiangli Q2.5 Pro Pins 8 & 12 are tied to `GND`.
> 2. **Always use `FlashMode=dio` (DIO 80MHz)** — the XMC flash on ESP32-S3 Super Mini panics with `ets_loader.c 78` under QIO.

---

## 🛠️ Scaling to 1, 2, or 4 Panels

By default, the 16-bit DMA engine in `matrix_128x128_TrueColor_Brightness_Studio.ino` is tuned for **2 panels (`128×128`)**:
* **2 Panels (`128×128`, default):** `MATRIX_WIDTH = 128`, `MATRIX_HEIGHT = 128`, `CHAINED_CHIPS = 16`, `BANK_CLKS = 4096` (Panel 1 top ➔ Panel 2 bottom).
* **1 Panel (`128×64`):** `MATRIX_WIDTH = 128`, `MATRIX_HEIGHT = 64`, `CHAINED_CHIPS = 8` (2048 shift clocks/row; also update `BANK_CLKS = 2048`, `s_shift_buf`, `pack_dma_line()`, and `ch = x / 16`).
* **4 Panels (`256×128`):** `MATRIX_WIDTH = 256`, `MATRIX_HEIGHT = 128`, `CHAINED_CHIPS = 32` (8192 shift clocks/row; requires updating `BANK_CLKS = 8192`, DMA buffers, and a 5V 40–60A PSU with dedicated power feeds per panel).

---

## ⚙️ Building & Flashing (Source or Prebuilt Binaries)

### Option 1: 1-Click Script (`compile_and_flash.bat`)
Run [compile_and_flash.bat](compile_and_flash.bat) and enter your COM port (default `COM11`).

### Option 2: Arduino IDE / CLI
* **Board:** `ESP32S3 Dev Module` (`esp32:esp32:esp32s3`)
* **USB CDC On Boot:** `Enabled` (`CDCOnBoot=cdc`)
* **Flash Mode:** `DIO 80MHz` (`FlashMode=dio`) — *Mandatory!*
* **Flash Size:** `4MB (32Mb)` (`FlashSize=4M`)
* **Partition Scheme:** `Default 4MB with spiffs`
* **PSRAM:** `QSPI PSRAM` (`PSRAM=enabled`)

```powershell
& "$env:LOCALAPPDATA\Programs\Arduino IDE\resources\app\lib\backend\resources\arduino-cli.exe" compile --fqbn esp32:esp32:esp32s3:CDCOnBoot=cdc,FlashMode=dio,PSRAM=enabled,FlashSize=4M "matrix_128x128_TrueColor_Brightness_Studio"
& "$env:LOCALAPPDATA\Programs\Arduino IDE\resources\app\lib\backend\resources\arduino-cli.exe" upload -p COM11 --fqbn esp32:esp32:esp32s3:CDCOnBoot=cdc,FlashMode=dio,PSRAM=enabled,FlashSize=4M "matrix_128x128_TrueColor_Brightness_Studio"
```

### Option 3: Flash Prebuilt `matrix_full_4MB.bin` from GitHub Releases
```powershell
python -m esptool --chip esp32s3 --port COM11 --before usb-reset --after hard-reset write-flash -z --flash-mode dio --flash-freq 80m --flash-size 4MB 0x0 matrix_full_4MB.bin
```

---

## ⌨️ Serial Console Commands

Baud rate: `115200`.
* `1` — `101.7 Hz` (`P=1`, `dwell=2012`)
* `2` — `76.85 Hz` (`P=1`, `dwell=4000`)
* `0` / `3..8` — Pure-Glow 1:1 (`P=2..8`, default `P=8` / `72.16 Hz`)
* `9` — Cycle dwell (`680 / 900 / 520`)
* `r` / `n` — Enable/disable `REG11 = 0x1180` (High-Efficiency S-PWM Boost)
* `b` — Toggle Boost / Base; `[` / `]` — adjust base scale
* `w` — Solid White; `a` — Default Artwork; `t` — RGBW Gradient; `c` — `1px` Geometry Test; `g` — `4×4` Brightness Grid
* `x` — Force-enable Wi-Fi AP for 120 seconds
* `?` / `h` — Print command help

---

## 📚 Дополнительная документация / Additional Documentation

* [matrix_128x128_TrueColor_Brightness_Studio/README.md](matrix_128x128_TrueColor_Brightness_Studio/README.md) — Подробная документация прошивки / Firmware guide (RU/EN)
* [android/README.md](android/README.md) — Документация Android-приложения Matrix Studio v1.7.6 / Android companion app guide (RU/EN)
* [HARDWARE_ARCHITECTURE_AND_PROTOCOL_GUIDE.md](HARDWARE_ARCHITECTURE_AND_PROTOCOL_GUIDE.md) — Спецификация DP3356, DP32020A и LCD_CAM / Hardware & protocol specification (EN/RU)
* [ESP32_S3_SUPERMINI_CHEAT_SHEET.md](ESP32_S3_SUPERMINI_CHEAT_SHEET.md) — Шпаргалка по ESP32-S3 Super Mini / ESP32-S3 Super Mini cheat sheet (RU/EN)
* [matrix_128x128_TrueColor_Brightness_Studio/FULL_PROJECT_REPORT_77HZ_TRUECOLOR.md](matrix_128x128_TrueColor_Brightness_Studio/FULL_PROJECT_REPORT_77HZ_TRUECOLOR.md) — Инженерный отчёт об исследовании DP3356 / DP3356 engineering report
