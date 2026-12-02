# Engineering Report: 77 Hz Turbo Breakthrough ➔ Final v3.1 72.16 Hz Pure-Glow & Android Studio
# Полный отчёт: Разгон до 77 Гц ➔ Финальная версия v3.1 (72.16 Гц Pure-Glow, AP+STA и Android)

> **Русский & English**  
> Данный отчёт фиксирует ключевое исследование физики чипа **Depuwei DP3356** (`REG04 = 0x04FF`, `REG06 = 0x0640` GCLK ×1, `REG08 = 0x08FF` 200%, `REG11 = 0x1180`), позволившее получить максимальную яркость и убрать мерцание, а также итоги финальной production-версии **v3.1**.  
> This report documents the physical investigation of **Depuwei DP3356** (`REG04 = 0x04FF`, `REG06 = 0x0640` GCLK ×1, `REG08 = 0x08FF` 200%, `REG11 = 0x1180`) that unlocked maximum brightness and eliminated flicker, together with the final **v3.1** production release.

## 🌐 Выбор языка / Language Navigation
* [🇷🇺 **Русская версия**](#-русская-версия)
* [🇬🇧 **English Version**](#-english-version)

---

# 🇷🇺 Русская версия

> **Примечание к финальной версии (v3.1):**  
> В финальной прошивке (`v3.1`) конвейер переведён с 8-битного `LCD_CAM` на **16-битный `LCD_CAM` + Ping-Pong GDMA (`20.00 МГц`)** с аппаратным формированием `RGB + LAT + OE + DCK + DIN`, режимом по умолчанию **72.16 Гц Pure-Glow 1:1 (`P=8`, `dwell=520`)**, поддержкой **Boost (`0x07`)**, подключением к домашней сети **AP+STA** (автоотключение AP через 60 с), сохранением `/boot_rgb888.bin` в LittleFS и нативным Android-приложением **Matrix Studio v1.7.6**.

**Дата исследования:** 1 ноября 2026 г. · **Финальный релиз:** декабрь 2026 г.  
**Проект:** Двухпанельная LED-матрица Qiangli Q2.5 Pro ($128 \times 128$, 1/32 scan)  
**Контроллер:** ESP32-S3 Super Mini (`ESP32-S3FH4R2`, 4MB Flash DIO, 2MB PSRAM QSPI)  
**Кремний драйверов:** 16 каскадированных чипов DP3356 на канал (14-бит S-PWM) + DP32020A (дешифратор строк)  
**Репозиторий:** `https://github.com/Liga1231/esp32s3-qiangli-q2.5-dp3356-dp32020a`

---

## 1. Главные достижения проекта

1. **Прорыв по кадровой частоте (77 Гц Turbo ➔ 72.16 Гц Pure-Glow 1:1):**
   * Тактовая частота шины данных поднята с 10 МГц до **20.00 МГц** (`PLL160M / 8`).
   * В финале v3.1 добавлен 16-битный конвейер `LCD_CAM + Ping-Pong GDMA` с режимом **Pure-Glow 1:1 (`P=8`, `dwell=520`, 72.16 Гц)** со строгой блокировкой 1:1 `OE` и `DP32020A` — мерцание полностью отсутствует и для глаза, и для камеры.

2. **Прорыв по физической яркости (Решение уравнения `REG04 + REG06`):**
   * Раскрыт и решён физический парадокс драйвера DP3356:
     * **`REG04 = 0x04FF`** (вместо `0x047F`) — аппаратное удвоение окна активного ШИМ со 127 до 255 тактов.
     * **`REG06 = 0x0640`** (вместо `0x0642`) — переключение внутреннего умножителя тактов GCLK в режим $\times 1$ (вместо $\times 3$).
   * **Физический результат:** Пачка импульсов S-PWM больше не «схлопывается» раньше времени, а равномерно заполняет всё разбланкированное окно строки, обеспечивая максимальную световую отдачу.

3. **☀️ Аппаратная регулировка яркости и Boost (Web Studio + Android):**
   * Глобальный слайдер **«Яркость экрана» (5%–100%)** (`0x06`) на лету пересчитывает 14-битную таблицу **Gamma 2.4** и перестраивает `grayFrame` без перезагрузки изображения.
   * Поддержка режима **Boost** (`0x07`) и сохранения состояния в LittleFS (`/boot_rgb888.bin`, `/boot_bright.txt`, `/boot_mode.txt`).

4. **24-битная TrueColor Studio (Web + Android v1.7.6):**
   * Передача полноцветных несжатых кадров RGB888 (пакет `0x05`, 49 155 байт) с 14-битным аппаратным S-PWM ($16\,384$ градации на канал).
   * Полная обработка изображений в браузере и нативном Android-приложении **Matrix Studio v1.7.6**.

---

## 2. Хронология исследований и проверка гипотез

```mermaid
flowchart TD
    T0["T0: Базис 10 МГц, 50 FPS<br/>Dwell = 2124 B"] --> DWELL_FAIL["Тест Dwell 3800 B:<br/>Яркость 0%, мерцание 40 FPS<br/>Пачка S-PWM гаснет за 200 мкс!"]
    DWELL_FAIL --> T3_T4["T3/T4: Разгон DCLK до 20 МГц (77 FPS)<br/>Мерцание исчезло, НО яркость та же!<br/>GCLK удвоился, пачка сжалась в 2 раза!"]
    T3_T4 --> T2["T2: Тест токового REG08<br/>[m] 0x3F (25%) -> упала в 4 раза!<br/>[b] 0xBF (100%) vs [f] 0xFF (200%)<br/>Ток доказанно на максимуме!"]
    T2 --> T5["T5: Прорыв REG04 + REG06<br/>[4] REG04 = 0x04FF (Длина ШИМ x2)<br/>[6] REG06 = 0x0640 (GCLK x1)<br/>Пачка растянута на всю строку!"]
    T5 --> WIN["ФИНАЛ v3.1: 16-бит LCD_CAM + Ping-Pong GDMA<br/>72.16 Гц Pure-Glow + AP+STA + Android v1.7.6"]
```

### Ключевые эксперименты:
* **Удлинение Dwell без изменения GCLK:** Сверх $\sim 200\ \mu\text{s}$ строка остаётся открытой впустую — S-PWM уже завершился.
* **Разгон DCLK с 10 до 20 МГц:** По формуле $F_{GCLK} = F_{DCLK} \times (\text{REG06}[2:0] + 1)$ ускорился и внутренний ШИМ, поэтому яркость без правки `REG06` не росла.
* **Токовый ЦАП `REG08`:** Тест `0x083F` (25%) vs `0x08BF` (100%) vs `0x08FF` (200%) доказал, что запись регистров работает и ток уже был на максимуме.
* **Прорыв `REG04 = 0x04FF` + `REG06 = 0x0640`:** Удвоение окна ШИМ и делитель GCLK $\times 1$ дали максимальную оптическую яркость.

---

## 3. Физический профиль регистров DP3356 в финальной прошивке

```cpp
static uint16_t s_active_regs[13] = {
    0x021F, // REG02: 32 линии сканирования (31 + 1 = 32)
    0x033F, // REG03: Group Number G_NUM = 63 (64 группы S-PWM)
    0x04FF, // REG04: МАКСИМАЛЬНАЯ ДЛИТЕЛЬНОСТЬ ШИМ (255 вместо 127) -> МАКС. ЯРКОСТЬ!
    0x0504, // REG05: Авто-калибровка утечек (подавление паразитной засветки)
    0x0640, // REG06: МНОЖИТЕЛЬ GCLK x1 (вместо x3) -> ШИМ-пачка растянута на всё окно!
    0x0700, // REG07: Баланс субпериодов / регенерация каналов
    0x08FF, // REG08: МАКСИМАЛЬНЫЙ ТОКОВЫЙ ЦАП 200% (255 / 255)
    0x0960, // REG09: Скорость открывания ключей затворов
    0x0ABE, // REG0A: Подавление шлейфов (Ghost cancellation)
    0x0B8B, // REG0B: Knee Voltage и фильтрация перекрёстных помех
    0x0CD8, // REG0C: High-Current Multiplier
    0x0D12, // REG0D: Аппаратная фильтрация помех шины
    0x1180  // REG11: High-Efficiency S-PWM Boost (Бит 7 = 1)
};
```

---

## 4. Спецификация таймингов (76.85 Гц vs 72.16 Гц Pure-Glow 1:1)

| Параметр | 77 Гц Turbo (`2`) | Pure-Glow 1:1 (`0`/`8`, по умолч.) | Описание |
|---|---|---|---|
| **Тактовый источник** | `PLL160M / 8` | `PLL160M / 8` | 20.00 МГц `LCD_PCLK` на `GPIO 41` |
| **Режим шины** | 16-бит `LCD_CAM i80` | 16-бит `LCD_CAM i80` | RGB + `LAT`, `OE`, `DCK`, `DIN` |
| **Сдвиг + проходы** | 1 проход (`dwell=4000`) | 1 Shift (`600`) + 7 Glow (`520`) | Строгая блокировка 1:1 `OE` и `DCK` |
| **Кадровая частота** | **76.85 Гц** | **72.16 Гц** | Без мерцания на глаз и камеру |

---

## 5. Протокол WebSocket (`/ws`) и HTTP

* **`0x01` (6 байт):** Одиночный пиксель `[0x01, x, y, r, g, b]`.
* **`0x02` (16 387 байт):** Совместимый 1-битный кадр.
* **`0x03` (2 байта):** Сохранение `/boot_rgb888.bin`, `/boot_mode.txt`, `/boot_bright.txt` в LittleFS (с паузой DMA).
* **`0x05` (49 155 байт):** Полный кадр RGB888 ($3 + 128 \times 128 \times 3$).
* **`0x06` (2 байта):** Яркость экрана `[0x06, 5..100]`.
* **`0x07` (2 байта):** Переключение `BASE` / `BOOST` `[0x07, 0|1]`.
* **HTTP AP+STA:** `GET /`, `GET /status`, `POST /wifi`, `POST /wifi/clear`.

## 6. Файлы проекта в репозитории

| Файл / Папка | Назначение |
|---|---|
| [matrix_128x128_TrueColor_Brightness_Studio.ino](matrix_128x128_TrueColor_Brightness_Studio.ino) | Финальная прошивка (16-бит LCD_CAM + Ping-Pong GDMA, AP+STA, LittleFS) |
| [web_ui_preview.html](web_ui_preview.html) | Исходный код веб-интерфейса Web Studio |
| [web_page_data.h](web_page_data.h) | Встроенный GZIP-массив веб-интерфейса |
| [README.md](README.md) | Документация прошивки (RU/EN) |
| [../android/README.md](../android/README.md) | Android-приложение Matrix Studio v1.7.6 (RU/EN) |
| [../README.md](../README.md) | Главный обзор и инструкции по прошивке (RU/EN) |

---
---

# 🇬🇧 English Version

> **Final v3.1 Production Note:**  
> In the final **v3.1** firmware, the display pipeline was upgraded to **16-bit `LCD_CAM` + Ping-Pong GDMA (`20.00 MHz`)** generating `RGB + LAT + OE + DCK + DIN` synchronously in hardware, defaulting to **72.16 Hz Pure-Glow 1:1 (`P=8`, `dwell=520`)**, with **Boost (`0x07`)**, **AP+STA home Wi-Fi provisioning** (60 s AP auto-off), LittleFS `/boot_rgb888.bin` persistence, and the native **Matrix Studio v1.7.6 Android app**.

**Research Date:** November 1, 2026 · **Final Release:** December 2026  
**Project:** Dual-panel Qiangli Q2.5 Pro ($128 \times 128$, 1/32 scan) LED Matrix  
**Controller:** ESP32-S3 Super Mini (`ESP32-S3FH4R2`, 4MB DIO Flash, 2MB QSPI PSRAM)  
**Driver Silicon:** 16 cascaded DP3356 chips per lane (14-bit S-PWM) + DP32020A row switches  
**Repository:** `https://github.com/Liga1231/esp32s3-qiangli-q2.5-dp3356-dp32020a`

---

## 1. Key Engineering Breakthroughs

1. **Flicker-Free Refresh Pipeline (77 Hz Turbo ➔ 72.16 Hz Pure-Glow 1:1):**
   * Raised the shift bus clock from 10 MHz to **20.00 MHz** (`PLL160M / 8`).
   * Upgraded in v3.1 to a 16-bit `LCD_CAM + Ping-Pong GDMA` engine running **Pure-Glow 1:1 (`P=8`, `dwell=520`, 72.16 Hz)** with strict 1:1 lock between `OE` and `DP32020A` row stepping — zero flicker to both the human eye and camera sensors.

2. **Optical Brightness Breakthrough (`REG04 + REG06` Coupling Solution):**
   * Solved the DP3356 PLL coupling paradox ($F_{GCLK} = F_{DCLK} \times (\text{REG06}[2:0] + 1)$):
     * **`REG04 = 0x04FF`** (up from `0x047F`) — doubles the active S-PWM counter window from 127 to 255.
     * **`REG06 = 0x0640`** (down from `0x0642`) — sets internal GCLK PLL multiplier to $\times 1$ instead of $\times 3$.
   * **Result:** The S-PWM burst fills the entire active row window instead of terminating prematurely, yielding maximum optical output.

3. **☀️ Hardware Screen Brightness & Boost (Web Studio + Android):**
   * Global **Screen Brightness (5%–100%)** (`0x06`) dynamically recomputes the 14-bit **Gamma 2.4** LUT and re-renders `grayFrame` without re-uploading the image.
   * Supports **Boost mode (`0x07`)** and LittleFS persistence (`/boot_rgb888.bin`, `/boot_bright.txt`, `/boot_mode.txt`).

4. **24-Bit TrueColor Studio (Web + Android v1.7.6):**
   * Uncompressed RGB888 frames (`0x05`, 49,155 bytes) mapped to 14-bit hardware S-PWM ($16,384$ levels/channel).

---

## 2. Production DP3356 Register Profile

```cpp
static uint16_t s_active_regs[13] = {
    0x021F, // REG02: 32 scan lines (31 + 1 = 32)
    0x033F, // REG03: Group Number G_NUM = 63 (64 S-PWM groups)
    0x04FF, // REG04: MAX S-PWM WINDOW (255 instead of 127) -> PEAK BRIGHTNESS
    0x0504, // REG05: Blanking / ghosting compensation
    0x0640, // REG06: GCLK PLL MULTIPLIER x1 (instead of x3) -> Full window stretch
    0x0700, // REG07: Sub-period balance
    0x08FF, // REG08: MAX ANALOG CURRENT DAC 200% (255 / 255)
    0x0960, // REG09: Constant-current gate slew control
    0x0ABE, // REG0A: Ghost cancellation
    0x0B8B, // REG0B: Knee voltage & crosstalk filtering
    0x0CD8, // REG0C: High-current multiplier
    0x0D12, // REG0D: Hardware bus EMI filter
    0x1180  // REG11: High-Efficiency S-PWM Boost (Bit 7 = 1)
};
```

---

## 3. Timing Specification (76.85 Hz vs 72.16 Hz Pure-Glow 1:1)

| Parameter | 77 Hz Turbo (`2`) | Pure-Glow 1:1 (`0`/`8`, default) | Notes |
|---|---|---|---|
| **Clock Source** | `PLL160M / 8` | `PLL160M / 8` | 20.00 MHz `LCD_PCLK` on `GPIO 41` |
| **Bus Mode** | 16-bit `LCD_CAM i80` | 16-bit `LCD_CAM i80` | RGB + `LAT`, `OE`, `DCK`, `DIN` |
| **Passes** | 1 pass (`dwell=4000`) | 1 Shift (`600`) + 7 Glow (`520`) | Strict 1:1 `OE`/`DCK` lock |
| **Frame Rate** | **76.85 Hz** | **72.16 Hz** | Flicker-free for eye & camera |

---

## 4. WebSocket (`/ws`) & HTTP Control Protocol

* **`0x01` (6 B):** Single live pixel `[0x01, x, y, r, g, b]`.
* **`0x02` (16,387 B):** Legacy 1-bit frame.
* **`0x03` (2 B):** Save `/boot_rgb888.bin`, `/boot_mode.txt`, `/boot_bright.txt` to LittleFS (with GDMA pause).
* **`0x05` (49,155 B):** Full 24-bit RGB888 frame ($3 + 128 \times 128 \times 3$).
* **`0x06` (2 B):** Hardware screen brightness `[0x06, 5..100]`.
* **`0x07` (2 B):** Toggle `BASE` / `BOOST` `[0x07, 0|1]`.
* **HTTP AP+STA:** `GET /`, `GET /status`, `POST /wifi`, `POST /wifi/clear`.

## 5. Repository Files

| File / Folder | Purpose |
|---|---|
| [matrix_128x128_TrueColor_Brightness_Studio.ino](matrix_128x128_TrueColor_Brightness_Studio.ino) | Final production firmware (16-bit LCD_CAM + Ping-Pong GDMA, AP+STA, LittleFS) |
| [web_ui_preview.html](web_ui_preview.html) | Web Studio source UI |
| [web_page_data.h](web_page_data.h) | Embedded gzip-compressed Web UI byte array |
| [README.md](README.md) | Firmware documentation (RU/EN) |
| [../android/README.md](../android/README.md) | Matrix Studio v1.7.6 Android app guide (RU/EN) |
| [../README.md](../README.md) | Root project overview & flashing guide (RU/EN) |
