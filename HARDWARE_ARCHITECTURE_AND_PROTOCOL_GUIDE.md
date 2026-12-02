# Depuwei DP3356 & DP32020A Hardware Architecture and Protocol Specification
## Полная техническая спецификация и руководство разработчика для LED-матриц Qiangli Q2.5 Pro на ESP32-S3

[![Architecture](https://img.shields.io/badge/Architecture-LCD__CAM%20%2B%20GDMA-blue.svg)]()
[![Driver](https://img.shields.io/badge/Column%20Driver-DP3356%2014--bit%20S--PWM-orange.svg)]()
[![Row Switch](https://img.shields.io/badge/Row%20Decoder-DP32020A%20P--MOSFET-red.svg)]()
[![Panel](https://img.shields.io/badge/Panel-Qiangli%20Q2.5%20Pro%20(1/32%20Scan)-green.svg)]()

> **Target Audience:** Hardware Engineers, Embedded C/C++ Developers, and **Autonomous AI Agents** (Google DeepMind Antigravity, Gemini, ChatGPT, Claude, etc.).  
> **Purpose:** Provide an exhaustive, turnkey engineering specification for driving **Qiangli Q2.5 Pro** LED panels with **Depuwei DP3356** column drivers and **DP32020A** row switches on **ESP32-S3** without third-party libraries. Any AI agent or developer can replicate this driver immediately from this document.

---

## 🌐 Table of Contents / Оглавление
1. [English Architectural Specification](#-english-architectural-specification)
   * [1. System Hardware & Panel Topology](#1-system-hardware--panel-topology)
   * [2. The Column Driver Silicon: Depuwei DP3356](#2-the-column-driver-silicon-depuwei-dp3356)
   * [3. The Row Decoder Silicon: Depuwei DP32020A](#3-the-row-decoder-silicon-depuwei-dp32020a)
   * [4. Why Standard HUB75 Libraries Fail](#4-why-standard-hub75-libraries-fail)
   * [5. Driver Initialization: The 13 Configuration Registers](#5-driver-initialization-the-13-configuration-registers)
   * [6. Real-Time Scan Pipeline & Timing Diagrams](#6-real-time-scan-pipeline--timing-diagrams)
   * [7. ESP32-S3 Hardware Acceleration (LCD_CAM + GDMA)](#7-esp32-s3-hardware-acceleration-lcd_cam--gdma)
   * [8. Complete Pinout & Critical Hardware Traps](#8-complete-pinout--critical-hardware-traps)
   * [9. Turnkey Blueprint / Minimal Working Implementation](#9-turnkey-blueprint--minimal-working-implementation)
2. [Русская архитектурная спецификация](#-русская-архитектурная-спецификация)
   * [1. Топология модулей и физическое устройство](#1-топология-модулей-и-физическое-устройство)
   * [2. Архитектура микросхем колонок: Depuwei DP3356](#2-архитектура-микросхем-колонок-depuwei-dp3356)
   * [3. Архитектура микросхем строк: Depuwei DP32020A](#3-архитектура-микросхем-строк-depuwei-dp32020a)
   * [4. Почему стандартные библиотеки HUB75 не работают](#4-почему-стандартные-библиотеки-hub75-не-работают)
   * [5. Инициализация драйверов: 13 конфигурационных регистров](#5-инициализация-драйверов-13-конфигурационных-регистров)
   * [6. Конвейер вывода кадра и временные диаграммы](#6-конвейер-вывода-кадра-и-временные-диаграммы)
   * [7. Аппаратное ускорение на ESP32-S3 (LCD_CAM + GDMA)](#7-аппаратное-ускорение-на-esp32-s3-lcd_cam--gdma)
   * [8. Распиновка и критические аппаратные ловушки](#8-распиновка-и-критические-аппаратные-ловушки)
   * [9. Готовый шаблон кода для AI-агентов](#9-готовый-шаблон-кода-для-ai-агентов)

---

# 🇬🇧 English Architectural Specification

## 1. System Hardware & Panel Topology

### Panel Specifications (Qiangli Q2.5 Pro):
- **Model / PCB Revision:** `Q2.5 S20B32 V1.1` (Qiangli Optoelectronics).
- **Physical Resolution:** $128 \times 64$ pixels per single module ($320\text{ mm} \times 160\text{ mm}$, pixel pitch $2.5\text{ mm}$).
- **Cascaded Resolution:** $128 \times 128$ pixels (two $128 \times 64$ modules cascaded vertically: Panel 1 on top, Panel 2 on bottom). Total 16,384 RGB pixels = 49,152 discrete LED chips.
- **Multiplex Scan Rate:** **1/32 scan**.
- **Split Display Geometry:** The panel is split into two simultaneous vertical halves:
  - **Top Half (Rows 0 to 31):** Driven by input channels `R1`, `G1`, `B1`.
  - **Bottom Half (Rows 32 to 63 on single panel / Rows 64 to 95 on dual):** Driven by input channels `R2`, `G2`, `B2`.
  - When multiplexing row $N$ ($0 \le N < 32$), Row $N$ and Row $N + 32$ are physically illuminated at the exact same instant.

```text
+-------------------------------------------------------------+
| PANEL 1 (Top Module: 128x64)                                |
|  - Rows 0..31   --> Driven by R1, G1, B1 (Top Half)         |
|  - Rows 32..63  --> Driven by R2, G2, B2 (Bottom Half)      |
+-------------------------------------------------------------+
| PANEL 2 (Bottom Module: 128x64) cascaded via HUB75 Ribbon   |
|  - Rows 64..95  --> Driven by R1, G1, B1 (Chained)          |
|  - Rows 96..127 --> Driven by R2, G2, B2 (Chained)          |
+-------------------------------------------------------------+
```

---

## 2. The Column Driver Silicon: Depuwei DP3356

The **Depuwei DP3356** (package SSOP24/QSOP24, pin-compatible with `DP3265S` and `DP3364S`) is a specialized constant-current column driver with an integrated **14-bit S-PWM (Scrambled Pulse Width Modulation)** generator.

### Key Silicon Features:
1. **16 Constant-Current Output Channels:** Each IC sinks current for 16 LED cathodes (red, green, or blue).
2. **Channel Cascading:** In a 128-column panel, 8 ICs are cascaded in series per color lane ($8 \times 16 = 128$ channels). In a dual-panel cascade ($128 \times 128$), 16 ICs are chained per lane ($16 \times 16 = 256$ channels).
3. **14-bit S-PWM Hardware Generator:** Unlike dumb shift registers (e.g. 74HC595 or basic MBI5024) where the microcontroller must toggle bits for every PWM slice, the DP3356 holds a 16-bit word in an internal SRAM register per channel. An internal high-speed PLL oscillator (`GCLK`) compares this value against an internal PWM counter and modulates the LED outputs completely autonomously.
4. **Internal GCLK PLL & The DCLK Coupling Law:**
   The internal S-PWM oscillator frequency $F_{\text{GCLK}}$ is mathematically coupled to the serial shift clock frequency $F_{\text{DCLK}}$:
   $$\mathbf{F_{\text{GCLK}} = F_{\text{DCLK}} \times (\text{REG06}[2:0] + 1)}$$
   This coupling is the primary reason why early driver attempts failed or produced dim displays:
   - When raising $F_{\text{DCLK}}$ from $10\text{ MHz}$ to $20\text{ MHz}$ with default PLL settings ($\times 3$), $F_{\text{GCLK}}$ tripled to $80\text{ MHz}$, causing the S-PWM burst to finish in only $50\ \mu\text{s}$ while the row remained open for $200\ \mu\text{s}$ (wasting 75% of the optical photon budget!).
   - **The Optimal Solution:** Setting $\text{REG06} = 0\text{x}0640$ (PLL multiplier $\times 1$) and $\text{REG04} = 0\text{x}04FF$ (PWM counter active window = 255) stretches the PWM pulses to span the entire $200.0\ \mu\text{s}$ row window, delivering maximum optical brightness at $77.00\text{ FPS}$.
5. **Analog Current Gain DAC (`REG08`):**
   The global peak current per channel is determined by an external reference resistor $R_{\text{ext}}$ and an internal 8-bit digital-to-analog converter configured via `REG08`. Setting `REG08 = 0x08FF` configures the maximum 200% force current ($I_{\text{out}} \approx 20\text{ mA}$ per LED).

---

## 3. The Row Decoder Silicon: Depuwei DP32020A

The **Depuwei DP32020A** (16-channel power P-MOSFET row switch, $R_{DS(on)} = 110\text{ m}\Omega$, peak current $-3.5\text{ A}$) manages the common anode supply for the 32 physical scan rows.

### Why Standard HUB75 Address Lines Do Not Work:
On classic LED matrices, the 16-pin connector pins labeled `A`, `B`, `C`, `D`, `E` connect to a 74HC138 binary decoder ($2^5 = 32$ rows). Setting $A=0, B=0, C=0, D=0, E=0$ selects Row 0.

**The Qiangli Q2.5 Pro does NOT have a binary decoder.** Instead, 2 cascaded DP32020A ICs act as a serial shift register with high-power P-MOSFET outputs:

| HUB75 Pin | Traditional Label | Actual DP32020A Function | ESP32-S3 Pin | Operational Requirement |
| :---: | :---: | :---: | :---: | :--- |
| **Pin 9** | **A** | **DCK** (Row Shift Clock & Blanking) | `GPIO 18` | Pulsed HIGH $\to$ LOW to advance row and trigger blanking. |
| **Pin 10** | **B** | **BK / RCK** (Configuration / Reset) | `GPIO 8` | Must be tied permanently **LOW** during scanning. |
| **Pin 11** | **C** | **DIN** (Row Serial Data In) | `GPIO 3` | Set **HIGH only for Row 0**, set **LOW for Rows 1..31**. |

### DP32020A Stepping Protocol:
1. At **Row 0** (start of frame):
   - Set `DIN (GPIO 3) = HIGH`.
   - Pulse `DCK (GPIO 18)`: `HIGH` for $200\text{ ns}$, then `LOW`. This loads a single `'1'` bit into the first internal PMOS stage.
   - Set `DIN (GPIO 3) = LOW`.
2. At **Rows 1 to 31**:
   - `DIN (GPIO 3)` remains `LOW`.
   - Pulse `DCK (GPIO 18)`: `HIGH` for $200\text{ ns}$, then `LOW`. The single `'1'` bit shifts to the next PMOS stage, energizing the subsequent physical row.
3. This single walking `'1'` bit sequentially enables Rows 0 through 31, while `DCK` transitions extinguish the previous row to prevent ghosting.

---

## 4. Why Standard HUB75 Libraries Fail

If an engineer connects this panel to a standard library (`ESP32-HUB75-MatrixPanel-I2S-DMA`, `Adafruit_Protomatter`, `FastLED`), the panel will remain completely dark or display vertical jittering lines:
1. **Wrong Row Addressing:** Standard libraries write binary numbers ($0, 1, 2\dots$) to A/B/C/D. On the DP32020A, this garbles the serial shift register, leaving all PMOS switches disabled.
2. **Missing DP3356 Register Initialization:** DP3356 boots with internal outputs disabled. Without the proprietary 13-register sequence, the chip rejects all incoming pixel data.
3. **Incompatible Latch Timings:** Standard HUB75 latches 1 bit per pixel per BCM sub-frame. DP3356 requires continuous 16-bit serial streams per channel with dedicated LE latching and OE S-PWM kick pulses.

---

## 5. Driver Initialization: The 13 Configuration Registers

Before sending pixel frames, the ESP32-S3 must program the DP3356 configuration registers using a bit-banged SPI handshake over `DCLK (GPIO 41)` and `LE (GPIO 40)`.

### Register Format & Bit Protocol (matches `write_dp3356_reg()`):
- Before each register write, `PIN_A (DCK)` is held `HIGH` (PMOS blanked), followed by a 3-clock `LE` pulse (`PRE_ACT`) and 14-clock `LE` pulse (`WR_CFG` unlock).
- The 16-bit register word (`[15:8]` = address, `[7:0]` = value, MSB first) is clocked **16 times across all cascaded chips (`256` DCLK cycles)** simultaneously on `R1/G1/B1/R2/G2/B2`, with `LE` asserted `HIGH` on the **last 5 DCLK cycles (`i >= 251`)**.

### Production Register Map (`s_active_regs[13]`):
```cpp
static uint16_t s_active_regs[13] = {
    0x021F,  // REG02: 32 scan lines (31 + 1 = 32)
    0x033F,  // REG03: Group Number G_NUM = 63 (64 S-PWM groups)
    0x04FF,  // REG04: S-PWM Counter Window = 255 (Max duty stretch)
    0x0504,  // REG05: Blanking / ghosting auto-calibration
    0x0640,  // REG06: GCLK PLL Multiplier = x1 (Prevents premature PWM cutoff at 20MHz DCLK)
    0x0700,  // REG07: Sub-period balance
    0x08FF,  // REG08: Master Analog Current DAC = 200% force gain (Peak brightness)
    0x0960,  // REG09: Constant-current gate slew control
    0x0ABE,  // REG0A: Ghost cancellation / low-gray coupling elimination
    0x0B8B,  // REG0B: Knee voltage & crosstalk filtering
    0x0CD8,  // REG0C: High-current multiplier
    0x0D12,  // REG0D: Hardware bus EMI filter
    0x1180   // REG11: High-Efficiency S-PWM Boost (Bit 7 = 1)
};
```

---

## 6. Real-Time Scan Pipeline & Timing Diagrams

### Line Scan Pipeline (Executed for each row $0 \le \text{row} < 32$):

```text
DCLK  __|~|_|~|_|~|_|~|_|~|_ ... _|~|__________________________________________ (4096 clocks @ 20.21 MHz)
DATA  --< Channel Grayscale Data Words >-------------------------------------- (4096 bytes per lane)
LE    _____________________________________|~~~~~~~~|_________________________ (Latch to S-PWM comparator)
DIN   ____|~~~~~~~~|__________________________________________________________ (HIGH only if row == 0)
DCK   _______|~~~~|___________________________________________________________ (Single clock advances PMOS)
OE    ________________________________________|~~~~~~~~~~~~~~~~~~~~~~~~~~~~|__ (S-PWM emission: 200 us)
```

### Time Budget per Line ($20.21\text{ MHz}$ DCLK):
- Shift $4096\text{ bytes} \times 8\text{ bits} = 4096\text{ clocks}$: $\frac{4096}{20.21\times 10^6} \approx \mathbf{202.7\ \mu\text{s}}$.
- S-PWM Dwell & Illumination (`DWELL_BYTES = 4000`): $\mathbf{197.9\ \mu\text{s}}$.
- Line period: $T_{\text{line}} \approx 405.8\ \mu\text{s}$.
- Full frame (32 lines): $T_{\text{frame}} = 32 \times 405.8\ \mu\text{s} = 12.99\text{ ms} \implies \mathbf{77.00\text{ FPS}}$ (rock-solid quartz lock).

---

## 7. ESP32-S3 Hardware Acceleration (16-Bit LCD_CAM + Ping-Pong GDMA)

CPU bit-banging 4096 clocks at 20 MHz requires 100% of both Xtensa cores and fails under Wi-Fi load. The ESP32-S3's hardware **LCD_CAM** peripheral in **16-bit parallel i80 mode** (`lcd_2byte_en = 1`) combined with **Ping-Pong GDMA** provides an autonomous, zero-jitter hardware engine.

### How it Works:
1. **LCD_CAM 16-bit Parallel Bus (`i80` mode):**
   - Each 16-bit word outputs all RGB and control lines synchronously on every tick of `LCD_PCLK (PIN_CLK 41)` at **20.00 MHz** (`PLL160M / 8`):
     - `Bit 0..5` $\to$ `R1, G1, B1, R2, G2, B2` (`GPIO 4, 5, 6, 7, 15, 16`)
     - `Bit 6` $\to$ `LAT / LE` (`GPIO 40`)
     - `Bit 7` $\to$ `OE / ROW` (`GPIO 2`)
     - `Bit 8` $\to$ `A / DCK` (`GPIO 18`)
     - `Bit 9` $\to$ `C / DIN` (`GPIO 3`)
2. **Pure-Glow 1:1 Multi-Pass Engine (`72.16 Hz` Default, `P = 8`):**
   - Each frame executes **1 data shift + glow pass** followed by **7 static zero-ISR Pure-Glow 1:1 passes** (`dwell = 520` clocks, `REG11 = 0x1180`) with strict 1:1 lock between `OE` and `DP32020A` row stepping.
   - Ping-Pong GDMA (`2` internal DMA banks) raises only 1 interrupt per row bank-swap, guaranteeing rock-solid refresh even during Wi-Fi / WebSocket traffic and LittleFS Flash writes.
3. **WebSocket & HTTP Control Plane:**
   - WebSocket `/ws` binary opcodes: `0x01` (1px), `0x02` (1-bit legacy), `0x03` (LittleFS save), `0x05` (24-bit RGB888, 49,155 B), `0x06` (5–100% hardware brightness), `0x07` (Base/Boost toggle).
   - HTTP AP+STA endpoints: `GET /` (gzip Web Studio), `GET /status` (JSON state), `POST /wifi` (`ssid`, `pass`), `POST /wifi/clear`.

---

## 8. Complete Pinout & Critical Hardware Traps

### Pin Mapping (ESP32-S3 Super Mini ➔ HUB75):
| Signal Name | HUB75 Pin | ESP32-S3 GPIO | Function |
| :---: | :---: | :---: | :--- |
| **R1** | Pin 1 | **GPIO 4** | Top Half Red Serial Stream |
| **G1** | Pin 2 | **GPIO 5** | Top Half Green Serial Stream |
| **B1** | Pin 3 | **GPIO 6** | Top Half Blue Serial Stream |
| **R2** | Pin 5 | **GPIO 7** | Bottom Half Red Serial Stream |
| **G2** | Pin 6 | **GPIO 15** | Bottom Half Green Serial Stream |
| **B2** | Pin 7 | **GPIO 16** | Bottom Half Blue Serial Stream |
| **CLK (DCLK)** | Pin 13 | **GPIO 41** | 20.21 MHz LCD_CAM Clock Output |
| **LAT (LE)** | Pin 14 | **GPIO 40** | Latch Enable Pulse |
| **OE** | Pin 15 | **GPIO 2** | S-PWM Trigger / Row Output Enable |
| **A (DCK)** | Pin 9 | **GPIO 18** | DP32020A Row Advance & Blanking |
| **B (BK)** | Pin 10 | **GPIO 8** | DP32020A Config Clock (Tied LOW) |
| **C (DIN)** | Pin 11 | **GPIO 3** | DP32020A Frame Marker (Row 0) |
| **GND** | Pins 4, 8, 12, 16 | **GND** | Common System Ground |

### ⚠️ Critical Hardware Traps:
1. **GPIO 42 Strapping Pin Trap:** GPIO 42 is the MTMS strapping pin on ESP32-S3. **NEVER connect GPIO 42 to the HUB75 connector**. If pulled high/low by the matrix at boot, the SoC halts in JTAG mode and will not run user code.
2. **Flash Mode DIO Trap:** The ESP32-S3 Super Mini uses an XMC flash memory chip that only supports Dual I/O. Compiling with `FlashMode=qio` causes an immediate `ets_loader.c 78` panic loop. **Always compile with `FlashMode=dio`**.
3. **USB CDC On Boot:** Native USB serial output requires `CDCOnBoot=cdc`.

---

## 9. Turnkey Blueprint / Minimal Working Implementation

The following snippet matches `write_dp3356_reg()` and `s_active_regs[13]` from [matrix_128x128_TrueColor_Brightness_Studio.ino](matrix_128x128_TrueColor_Brightness_Studio/matrix_128x128_TrueColor_Brightness_Studio.ino) (with `PIN_A` blanking, `PRE_ACT` / `WR_CFG` unlock, 256-clock broadcast over `R1..B2`, and 5-clock `LE` strobe):

```cpp
static const uint16_t DP3356_REGS[13] = {
    0x021F, 0x033F, 0x04FF, 0x0504, 0x0640, 0x0700, 0x08FF,
    0x0960, 0x0ABE, 0x0B8B, 0x0CD8, 0x0D12, 0x1180
};

void write_dp3356_reg(uint16_t reg_word) {
    GPIO.out_w1ts = (1UL << PIN_A); // Blank PMOS rows
    esp_rom_delay_us(2);
    set_gpio_for_clk_pulses(PIN_LE, 3);   // PRE_ACT
    for (int i = 0; i < 16; i++) CLK_PULSE();
    set_gpio_for_clk_pulses(PIN_LE, 14);  // WR_CFG unlock
    for (int i = 0; i < 8; i++) CLK_PULSE();

    for (int i = 0; i < 256; i++) {
        const bool bit = (reg_word >> (15 - (i % 16))) & 1;
        if (bit) GPIO.out_w1ts = ALL_RGB_MASK;
        else     GPIO.out_w1tc = ALL_RGB_MASK;

        if (i >= 256 - 5) GPIO.out1_w1ts.val = LAT_MASK;
        else              GPIO.out1_w1tc.val = LAT_MASK;
        CLK_PULSE();
    }
    GPIO.out1_w1tc.val = LAT_MASK;
    GPIO.out_w1tc = ALL_RGB_MASK;
    for (int i = 0; i < 8; i++) CLK_PULSE();
}
```

* **Full Production Firmware:** [matrix_128x128_TrueColor_Brightness_Studio.ino](matrix_128x128_TrueColor_Brightness_Studio/matrix_128x128_TrueColor_Brightness_Studio.ino)
* **Android Companion App (v1.7.6):** [android/README.md](android/README.md)
* **1-Click Flash Helper:** [compile_and_flash.bat](compile_and_flash.bat)

---

# 🇷🇺 Русская архитектурная спецификация

## 1. Топология модулей и физическое устройство

### Параметры панели (Qiangli Q2.5 Pro):
- **Модель / Ревизия платы:** `Q2.5 S20B32 V1.1` производства Qiangli Optoelectronics.
- **Разрешение модуля:** $128 \times 64$ пикселя ($320\text{ мм} \times 160\text{ мм}$, шаг пикселя $2.5\text{ мм}$).
- **Каскадная сборка:** $128 \times 128$ пикселей (2 панели $128 \times 64$, соединённые вертикально: Панель 1 — сверху, Панель 2 — снизу). Всего 16 384 RGB-пикселя (49 152 светодиодных кристалла).
- **Мультиплексирование:** **1/32 scan**.
- **Разделение строк:** Физически каждая панель поделена на две половины:
  - **Верхняя половина (Строки 0–31):** каналы `R1`, `G1`, `B1`.
  - **Нижняя половина (Строки 32–63):** каналы `R2`, `G2`, `B2`.
  - В любой момент времени одновременно горят 2 строки: строка $N$ и строка $N + 32$.

---

## 2. Архитектура микросхем колонок: Depuwei DP3356

Микросхема **Depuwei DP3356** — это 16-канальный драйвер постоянного тока со встроенным **14-битным аппаратным генератором S-PWM** и собственным блоком умножителя частоты (PLL GCLK).

### Ключевые особенности кремния:
1. **16 каналов постоянного тока:** Микросхема коммутирует катоды светодиодов.
2. **Каскадирование:** На одну панель 128 колонок приходится 8 чипов в цепочке ($8 \times 16 = 128$). Для двух панелей каскадом ($128 \times 128$) в шину включены 16 чипов ($16 \times 16 = 256$ выходов на линию).
3. **14-битный аппаратный ШИМ:** В отличие от простых сдвиговых регистров (74HC595 / MBI5024), в чип DP3356 передаются полные 16-битные слова яркости для каждого канала. Внутренний генератор GCLK сам сравнивает это значение со счётчиком ШИМ и модулирует свечение светодиодов без участия процессора.
4. **Физическая связь частот DCLK и GCLK:**
   Внутренняя частота ШИМ $F_{\text{GCLK}}$ жестко привязана к внешней частоте сдвига данных $F_{\text{DCLK}}$:
   $$\mathbf{F_{\text{GCLK}} = F_{\text{DCLK}} \times (\text{REG06}[2:0] + 1)}$$
   Именно эта формула объясняет, почему ранние попытки запустить панель на высокой частоте давали тусклую картинку:
   - При разгоне DCLK до $20\text{ МГц}$ со стандартным множителем $\times 3$ частота GCLK взлетала до $80\text{ МГц}$, из-за чего пачка ШИМ сгорала за $50\ \mu\text{s}$, в то время как строка оставалась открытой $200\ \mu\text{s}$ (терялось 75% световой энергии).
   - **Решение:** Установка $\text{REG06} = 0\text{x}0640$ (множитель $\times 1$) в связке с $\text{REG04} = 0\text{x}04FF$ (окно ШИМ 255) растянула пачку импульсов ровно на $200.0\ \mu\text{s}$, выдав 100% оптической яркости при **77.00 Гц**.
5. **Токовый ЦАП (`REG08`):**
   Регистр `0x08` управляет аналоговым током диодов. Значение `REG08 = 0x08FF` включает максимальный режим форсированного тока 200% ($I \approx 20\text{ мА}$ на канал).

---

## 3. Архитектура микросхем строк: Depuwei DP32020A

Микросхема **Depuwei DP32020A** — 16-канальный силовой P-MOSFET ключ ($R_{DS(on)} = 110\text{ м}\Omega$, пиковый ток $-3.5\text{ А}$) со встроенным сдвиговым регистром и схемой бланкирования.

### Почему стандартная адресация A, B, C, D, E не работает:
На классических матрицах HUB75 пины A, B, C, D, E идут на дешифратор 74HC138 (двоичный код строки).

**На Qiangli Q2.5 Pro двоичного дешифратора НЕТ.** Линии разъема HUB75 переназначены на управление сдвиговым регистром:
- **Pin 9 (A) $\to$ DCK:** Такт сдвига строки и гашение (P-MOSFET step & blanking).
- **Pin 10 (B) $\to$ BK / RCK:** Конфигурационный такт. Должен быть постоянно **LOW**.
- **Pin 11 (C) $\to$ DIN:** Вход данных сдвигового регистра строки. **HIGH только на Строке 0**, на остальных строках **LOW**.

По регистру DP32020A бежит единственная логическая единица, по очереди открывая силовые ключи строк с 0 по 31.

---

## 4. Почему стандартные библиотеки HUB75 не работают

1. **Несовместимость адресации строк:** Попытка слать двоичные числа $0, 1, 2\dots$ на выводы A/B/C приводит к тому, что регистр DP32020A сбивается, и строки не открываются вообще.
2. **Отсутствие инициализации регистров DP3356:** При включении питания чип находится в заблокированном спящем режиме. Без передачи 13 конфигурационных регистров выходы микросхем физически отключены.
3. **Неверный протокол защелки:** Обычные библиотеки используют 1-битный BCM-ШИМ. Чип DP3356 ждет поток 16-битных слов с подтверждением защелки LE и стробом запуска ШИМ на выводе OE.

---

## 5. Инициализация драйверов: 13 конфигурационных регистров

Перед выводом кадров ESP32-S3 программирует регистры DP3356 через `write_dp3356_reg()`: при гашении `PIN_A = HIGH` подаются импульсы разблокировки `LE` (3 такта `PRE_ACT`, затем 14 тактов `WR_CFG`), после чего 16-битное слово регистра (MSB first) передаётся **16 раз подряд (`256` тактов `DCLK`)** по линиям `R1..B2` со стробом `LE` на последних 5 тактах:

```cpp
static uint16_t s_active_regs[13] = {
    0x021F,  // REG02: 32 линии сканирования (31 + 1 = 32)
    0x033F,  // REG03: Group Number G_NUM = 63 (64 группы S-PWM)
    0x04FF,  // REG04: Длина активного окна ШИМ = 255 (максимальная яркость)
    0x0504,  // REG05: Авто-калибровка утечек (подавление паразитной засветки)
    0x0640,  // REG06: Множитель PLL GCLK = x1 (растягивание импульса на всё окно)
    0x0700,  // REG07: Баланс субпериодов
    0x08FF,  // REG08: Аналоговый ЦАП тока = 200% (максимальная сила света)
    0x0960,  // REG09: Скорость открывания ключей затворов
    0x0ABE,  // REG0A: Подавление шлейфов (Ghost cancellation)
    0x0B8B,  // REG0B: Knee Voltage и фильтрация перекрёстных помех
    0x0CD8,  // REG0C: High-Current Multiplier
    0x0D12,  // REG0D: Аппаратная фильтрация помех шины
    0x1180   // REG11: High-Efficiency S-PWM Boost (Бит 7 = 1)
};
```

---

## 6. Конвейер вывода кадра и временные диаграммы

Каждая из 32 строк выводится следующим циклом:
1. По шине `DCLK` на частоте $20.21\text{ МГц}$ в 6 линий данных передаются $4096\text{ байт}$ (16 чипов $\times$ 16 каналов $\times$ 16 бит).
2. Подается импульс `LE (GPIO 40)` длительностью $200\text{ нс}$ — данные фиксируются в компараторах чипа.
3. Переключается строка DP32020A:
   - Если Строка 0: `DIN = HIGH`, импульс `DCK`, затем `DIN = LOW`.
   - Если Строки 1..31: `DIN = LOW`, импульс `DCK`.
4. На линию `OE (GPIO 2)` подается разрешающий строб — чип DP3356 запускает внутренний 14-битный S-PWM на $200.0\ \mu\text{s}$.
5. Период строки составляет $405.8\ \mu\text{s}$. Полный кадр из 32 строк длится ровно $12.99\text{ мс}$, что дает **стабильные 77.00 FPS (77 Гц)**.

---

## 7. Аппаратное ускорение на ESP32-S3 (16-бит LCD_CAM + Ping-Pong GDMA)

* Вывод 4096 слов на строку при частоте 20 МГц программным битовым перебором загружает оба ядра и срывается под нагрузкой Wi-Fi.
* **Аппаратное решение (v3.1):** В финальной прошивке задействован **16-битный режим `LCD_CAM i80`** (`lcd_2byte_en = 1`, `20.00 МГц` = `PLL160M / 8`) и **Ping-Pong GDMA**.
* В каждом 16-битном слове синхронно передаются как цвета `R1..B2` (`биты 0..5`), так и управляющие линии `LAT` (`бит 6`), `OE` (`бит 7`), `DCK/A` (`бит 8`) и `DIN/C` (`бит 9`).
* Режим по умолчанию — **Pure-Glow 1:1 (`72.16 Гц`, `P = 8`, `dwell = 520`, `REG11 = 0x1180`)**: 1 проход сдвига + 7 статических проходов свечения с 1 прерыванием на банк строки.
* Протокол управления: WebSocket `/ws` (`0x01`, `0x02`, `0x03`, `0x05` RGB888, `0x06` яркость, `0x07` Boost) и HTTP AP+STA (`GET /`, `GET /status`, `POST /wifi`, `POST /wifi/clear`).

---

## 8. Распиновка и критические аппаратные ловушки

### Распиновка (ESP32-S3 Super Mini ➔ HUB75):
* `GPIO 4` $\to$ **R1**
* `GPIO 5` $\to$ **G1**
* `GPIO 6` $\to$ **B1**
* `GPIO 7` $\to$ **R2**
* `GPIO 15` $\to$ **G2**
* `GPIO 16` $\to$ **B2**
* `GPIO 41` $\to$ **CLK** (Тактовый сигнал 20.00 МГц `LCD_PCLK`)
* `GPIO 40` $\to$ **LAT** (Защелка данных LE)
* `GPIO 2` $\to$ **OE** (Строб запуска S-PWM)
* `GPIO 18` $\to$ **A** (Тактирование сдвига строк DCK)
* `GPIO 8` $\to$ **B** (Постоянный LOW)
* `GPIO 3` $\to$ **C** (Данные начала кадра DIN)

### ⚠️ Критические аппаратные ловушки:
1. **Вывод GPIO 42 (MTMS):** Является системным пином аппаратного выбора режима загрузки ESP32-S3. **Никогда не подключайте GPIO 42 к разъему HUB75!** Иначе плата повиснет при старте в режиме отладчика JTAG.
2. **Режим памяти Flash Mode DIO 80MHz:** Плата ESP32-S3 Super Mini оснащена Flash-памятью XMC, работающей только в режиме Dual I/O. Выбор режима QIO приводит к циклической перезагрузке с ошибкой `ets_loader.c 78`.
3. **USB CDC On Boot:** Для работы виртуального COM-порта режим CDC обязан быть включен (`CDCOnBoot=cdc`).

---

## 9. Готовый шаблон кода для AI-агентов

Для мгновенной интеграции в новые проекты используйте готовые проверенные константы инициализации и распиновки из репозитория:
* **Флагманский исходный код:** [matrix_128x128_TrueColor_Brightness_Studio.ino](matrix_128x128_TrueColor_Brightness_Studio/matrix_128x128_TrueColor_Brightness_Studio.ino)
* **Android-приложение (v1.7.6):** [android/README.md](android/README.md)
* **Готовый батник сборки:** [compile_and_flash.bat](compile_and_flash.bat)
