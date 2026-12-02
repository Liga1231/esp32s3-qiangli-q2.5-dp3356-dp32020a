/*
 * ============================================================================
 * ESP32-S3 16-BIT LCD_CAM + GDMA TRUECOLOR STUDIO (72 Hz P=8 1:1 Pure-Glow)
 * Hardware: ESP32-S3FH4R2 (Super Mini) + Dual Qiangli Q2.5 Pro (128x128)
 * Driver Silicon: 16 Chained DP3356 per lane (14-bit S-PWM) + DP32020A
 * ============================================================================
 * Features:
 *   - 20.000 MHz Hardware PCLK (DCLK) via 16-bit LCD_CAM i80 parallel bus
 *   - Strict 1:1 PIN_OE (ROW) to DP32020A DCK lock (unbroken 4096-clk shift + Pure-Glow)
 *   - 72.16 Hz default: P=8 (1 Shift + 7 Pure-Glow 1:1 passes, dwell=520, REG11=0x1180)
 *   - Hardware-synchronized RGB (0..5), LAT (6), OE (7), DCK (8), DIN (9)
 *   - 1 IRQ per row bank-swap for zero-jitter Ping-Pong DMA refill
 *   - Full 4.6 A solid-white output (scale=1.00) + 5-100% Web Brightness slider
 *   - Single-source-of-truth 24-bit RGB888 buffer in PSRAM & LittleFS
 * ============================================================================
 */

#include <Arduino.h>
#include <WiFi.h>
#include <AsyncTCP.h>
#include <ESPAsyncWebServer.h>
#include <LittleFS.h>
#include "freertos/FreeRTOS.h"
#include "esp_rom_sys.h"
#include "esp_rom_gpio.h"
#include "esp_heap_caps.h"
#include "soc/gpio_sig_map.h"
#include "soc/lcd_cam_struct.h"
#include "soc/lcd_cam_reg.h"
#include "soc/periph_defs.h"
#include "driver/periph_ctrl.h"
#include "esp_private/gdma.h"
#include "esp32s3/rom/lldesc.h"
#include "driver/pcnt.h"
#include "web_page_data.h"
#include "matrix128x128_data.h"

// ---------------- Physical Pinout (ESP32-S3 Super Mini) ----------------
#define PIN_R1  4
#define PIN_G1  5
#define PIN_B1  6
#define PIN_R2  7
#define PIN_G2  15
#define PIN_B2  16

#define PIN_CLK 41
#define PIN_LE  40
#define PIN_OE  2
#define PIN_A   18   // DP32020A DCK (Row shift clock + HIGH=blanking)
#define PIN_B   8    // DP32020A BK/RCK (Constant LOW)
#define PIN_C   3    // DP32020A DIN (Row 0 marker)
#define ONBOARD_LED 47

#define MATRIX_WIDTH      128
#define MATRIX_HEIGHT     128
#define ROWS              32
#define CHAINED_CHIPS     16
#define CHANNELS_PER_CHIP 16
#define GRAY_BITS         14
#define GRAY_MAX          ((1u << GRAY_BITS) - 1u) // 16383

#define BIT_R1   (1u << 0)
#define BIT_G1   (1u << 1)
#define BIT_B1   (1u << 2)
#define BIT_R2   (1u << 3)
#define BIT_G2   (1u << 4)
#define BIT_B2   (1u << 5)
#define BIT_LAT  (1u << 6)
#define BIT_OE   (1u << 7)
#define BIT_DCK  (1u << 8)
#define BIT_DIN  (1u << 9)

#define ALL_RGB_MASK ((1UL << PIN_R1) | (1UL << PIN_G1) | (1UL << PIN_B1) | \
                      (1UL << PIN_R2) | (1UL << PIN_G2) | (1UL << PIN_B2))
#define CLK_MASK (1UL << (PIN_CLK - 32))
#define LAT_MASK (1UL << (PIN_LE - 32))

#define CLK_PULSE() do { \
    GPIO.out1_w1ts.val = CLK_MASK; \
    __asm__ __volatile__("nop; nop; nop; nop;"); \
    GPIO.out1_w1tc.val = CLK_MASK; \
    __asm__ __volatile__("nop; nop; nop; nop;"); \
} while (0)

// Software scale envelope (P=8 dwell=520 Pure-Glow 1:1 calibrated at 4.6 A solid white for 1.00)
static constexpr float MAX_SAFE_SCALE = 1.00f;
static float           s_base_scale   = 1.00f;
static float           s_boost_scale  = MAX_SAFE_SCALE;

static inline float get_active_mode_scale(bool boost) {
    float s = boost ? s_boost_scale : s_base_scale;
    if (s < 0.10f) s = 0.10f;
    if (s > MAX_SAFE_SCALE) s = MAX_SAFE_SCALE;
    return s;
}

static uint16_t s_active_regs[13] = {
    0x021F, // [0]  REG02: 32 scan lines (31 + 1)
    0x033F, // [1]  REG03: 64 S-PWM groups
    0x04FF, // [2]  REG04: max active PWM length (255)
    0x0504, // [3]  REG05: blanking / ghosting comp
    0x0640, // [4]  REG06: PLL GCLK multiplier x1
    0x0700, // [5]  REG07: sub-period balance
    0x08FF, // [6]  REG08: Max constant current DAC (200%)
    0x0960, // [7]  REG09: constant current mode
    0x0ABE, // [8]  REG0A: low-gray coupling elim
    0x0B8B, // [9]  REG0B: knee voltage
    0x0CD8, // [10] REG0C: display mode
    0x0D12, // [11] REG0D: EMI
    0x1180  // [12] REG11: high-efficiency S-PWM boost (bit 7 = 1)
};

// PSRAM Buffers (Single source of truth: s_raw_rgb888)
static uint16_t (*grayFrame)[16][CHAINED_CHIPS][6] = NULL;
static uint8_t  *s_raw_rgb888 = NULL;
static uint8_t  *s_frame_recv_buf = NULL;
static size_t    s_frame_recv_idx = 0;

static uint16_t srgbToLinear14[256];
static uint8_t  s_display_brightness_pct = 100;
static bool     s_boost_enabled = false;

static volatile bool     s_rebuild_all_dirty = false;
static volatile uint32_t s_dirty_line_mask = 0;
static volatile bool     s_boost_dirty = false;
static volatile bool     s_target_boost_state = false;
static volatile bool     s_save_requested = false;
static volatile uint8_t  s_save_mode_id = 1;
static volatile uint32_t s_rx_frame_counter = 0;

#define ACTIVE_FRAME_BYTES (ROWS * 16 * CHAINED_CHIPS * sizeof(uint32_t))
#define FRAME_LEGACY_BYTES (MATRIX_WIDTH * MATRIX_HEIGHT + 3)
#define RAW_RGB_BYTES      (MATRIX_WIDTH * MATRIX_HEIGHT * 3)
#define FRAME_RGB_BYTES    (RAW_RGB_BYTES + 3)
#define FRAME_PACKET_BYTES (FRAME_RGB_BYTES + 4)
#define GRAY_FRAME_BYTES   (ROWS * 16 * CHAINED_CHIPS * 6 * sizeof(uint16_t))

// Internal DMA SRAM Buffers (8-bit shift source 131 KB + Ping-Pong 16-bit LCD_CAM = 16 KB)
#define BANK_CLKS           4096                // 1 full row (16 words x 16 chips x 16 bits)
#define BANK_SLICES         4                   // 4 descriptors x 1024 clocks
#define CHUNK_CLKS          1024

enum ScanMode : uint8_t {
    SCAN_MODE_101HZ          = 1, // P=1, dwell=2012 clks (100.6 us) -> 101.71 Hz
    SCAN_MODE_77HZ           = 2, // P=1, dwell=4000 clks (200.0 us) -> 76.85 Hz
    SCAN_MODE_PUREGLOW_100HZ = 3  // P=2..8: 1 Shift+Glow pass + (P-1) Pure-Glow passes, strict 1:1 OE+DCK
};

static uint8_t  (*s_shift_buf)[4096] = NULL;     // 131,072 B internal SRAM
static uint16_t (*s_dma_bank)[BANK_CLKS] = NULL; // 16,384 B internal DMA SRAM

static uint16_t s_head_suffix_w4[32]    __attribute__((aligned(4)));
static uint16_t s_head_suffix_w12[32]   __attribute__((aligned(4)));
static uint16_t s_head_step_next[24]    __attribute__((aligned(4)));
static uint16_t s_head_step_row0[48]    __attribute__((aligned(4)));
static uint16_t s_dwell_zero_buf[2048]  __attribute__((aligned(4))); // 4096 B max; each descriptor <= 4000 B (< 4095 B limit)
static uint16_t s_vsync_buf[24]         __attribute__((aligned(4)));

#define PG_MAX_PASSES       7                   // Up to P=8 total passes (1 Shift + 7 static zero-ISR Pure-Glow passes)

static lldesc_t  s_bank_data_desc[2][BANK_SLICES] __attribute__((aligned(4)));
static lldesc_t  s_extra_desc[2]                  __attribute__((aligned(4)));
static lldesc_t  s_dwell_a_desc[2]                __attribute__((aligned(4)));
static lldesc_t  s_dwell_b_desc[2]                __attribute__((aligned(4)));
static lldesc_t  s_bank_sw_desc[2]                __attribute__((aligned(4)));
static lldesc_t  s_pg_w4_desc[PG_MAX_PASSES][ROWS] __attribute__((aligned(4)));
static lldesc_t  s_pg_dw_desc[PG_MAX_PASSES][ROWS] __attribute__((aligned(4)));
static lldesc_t  s_pg_sw_desc[PG_MAX_PASSES][ROWS] __attribute__((aligned(4)));
static lldesc_t  s_desc_vsync                     __attribute__((aligned(4)));
static lldesc_t  s_desc_boot_pad                  __attribute__((aligned(4)));
static lldesc_t  s_desc_boot_row0                 __attribute__((aligned(4)));
static lldesc_t  s_desc_boot_vsync                __attribute__((aligned(4)));
static lldesc_t *s_start_desc = &s_desc_boot_pad;

static volatile uint8_t  s_scan_mode       = SCAN_MODE_PUREGLOW_100HZ;
static volatile uint32_t s_glow_total_passes = 8;   // 1 Shift+Glow + 7 Pure-Glow 1:1 passes (~72.2 Hz, 4.6 A peak)
static volatile uint32_t s_pure_glow_dwell = 520;   // 520 clks (26 us) per Pure-Glow row
static volatile uint32_t s_slots_per_frame = ROWS * 8u;

static gdma_channel_handle_t s_dma_chan = NULL;
static volatile uint32_t s_frame_counter = 0;
static volatile uint32_t s_bank0_next_row = 2;
static volatile uint32_t s_bank1_next_row = 3;
static volatile uint32_t s_vsync_armed_cnt = 0;
static volatile uint32_t s_fill_us = 0;
static volatile uint32_t s_isr_bank0_cnt = 0;
static volatile uint32_t s_isr_bank1_cnt = 0;

static const uint8_t data_pins[10] = {
    PIN_R1, PIN_G1, PIN_B1, PIN_R2, PIN_G2, PIN_B2, PIN_LE, PIN_OE, PIN_A, PIN_C
};
static const uint32_t sig_indices[10] = {
    LCD_DATA_OUT0_IDX, LCD_DATA_OUT1_IDX, LCD_DATA_OUT2_IDX,
    LCD_DATA_OUT3_IDX, LCD_DATA_OUT4_IDX, LCD_DATA_OUT5_IDX,
    LCD_DATA_OUT6_IDX, LCD_DATA_OUT7_IDX, LCD_DATA_OUT8_IDX,
    LCD_DATA_OUT9_IDX
};

// ---------------- DP3356 Register Bit-Bang Helpers ----------------
static inline void set_gpio_for_clk_pulses(uint32_t pin, uint32_t width) {
    if (pin >= 32) GPIO.out1_w1ts.val = (1UL << (pin - 32));
    else GPIO.out_w1ts = (1UL << pin);
    while (width-- > 0) CLK_PULSE();
    if (pin >= 32) GPIO.out1_w1tc.val = (1UL << (pin - 32));
    else GPIO.out_w1tc = (1UL << pin);
    CLK_PULSE();
}

static void write_dp3356_reg(uint16_t reg_word) {
    GPIO.out_w1ts = (1UL << PIN_A); // Blank PMOS rows
    esp_rom_delay_us(2);
    set_gpio_for_clk_pulses(PIN_LE, 3);
    for (int i = 0; i < 16; i++) CLK_PULSE();
    set_gpio_for_clk_pulses(PIN_LE, 14);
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

static void dp3364_init() {
    set_gpio_for_clk_pulses(PIN_LE, 15);
}

// ---------------- Gamma 2.4 & Pixel Conversion ----------------
static void build_gamma_table(float factor = 1.0f) {
    if (factor < 0.01f) factor = 0.01f;
    if (factor > 1.00f) factor = 1.00f;
    for (uint32_t i = 0; i < 256; ++i) {
        const float s = (float)i / 255.0f;
        const float linear = (s <= 0.04045f)
            ? (s / 12.92f)
            : powf((s + 0.055f) / 1.055f, 2.4f);
        uint32_t v = (uint32_t)(linear * (float)GRAY_MAX * factor + 0.5f);
        if (v > GRAY_MAX) v = GRAY_MAX;
        srgbToLinear14[i] = (uint16_t)v;
    }
}

static inline void write_gray_from_rgb(uint32_t x, uint32_t y, uint8_t r, uint8_t g, uint8_t b) {
    const uint32_t line = y % 32;
    const bool is_bottom = ((y % 64) >= 32);
    const uint32_t col = x % 16;
    const uint32_t ch = (y < 64) ? (8 + (x / 16)) : (x / 16);
    const uint32_t lane = is_bottom ? 3 : 0;

    grayFrame[line][col][ch][lane + 0] = srgbToLinear14[r];
    grayFrame[line][col][ch][lane + 1] = srgbToLinear14[g];
    grayFrame[line][col][ch][lane + 2] = srgbToLinear14[b];
}

static void set_matrix_pixel(uint32_t x, uint32_t y, uint8_t r, uint8_t g, uint8_t b) {
    if (x >= MATRIX_WIDTH || y >= MATRIX_HEIGHT) return;
    const size_t rgb_idx = (y * MATRIX_WIDTH + x) * 3;
    s_raw_rgb888[rgb_idx + 0] = r;
    s_raw_rgb888[rgb_idx + 1] = g;
    s_raw_rgb888[rgb_idx + 2] = b;

    write_gray_from_rgb(x, y, r, g, b);
    __atomic_fetch_or(&s_dirty_line_mask, (1UL << (y % 32)), __ATOMIC_SEQ_CST);
}

static void rebuild_gray_from_raw_rgb() {
    size_t idx = 0;
    for (uint32_t y = 0; y < MATRIX_HEIGHT; ++y) {
        const uint32_t line = y % 32;
        const bool is_bottom = ((y % 64) >= 32);
        const uint32_t lane = is_bottom ? 3 : 0;
        for (uint32_t x = 0; x < MATRIX_WIDTH; ++x) {
            const uint32_t col = x % 16;
            const uint32_t ch = (y < 64) ? (8 + (x / 16)) : (x / 16);
            uint8_t r = s_raw_rgb888[idx++];
            uint8_t g = s_raw_rgb888[idx++];
            uint8_t b = s_raw_rgb888[idx++];
            grayFrame[line][col][ch][lane + 0] = srgbToLinear14[r];
            grayFrame[line][col][ch][lane + 1] = srgbToLinear14[g];
            grayFrame[line][col][ch][lane + 2] = srgbToLinear14[b];
        }
    }
}

static void apply_full_rgb888(const uint8_t *rgb_data, size_t len) {
    if (len < RAW_RGB_BYTES) return;
    if (rgb_data != s_raw_rgb888) {
        memcpy(s_raw_rgb888, rgb_data, RAW_RGB_BYTES);
    }
    s_rebuild_all_dirty = true;
    s_rx_frame_counter++;
}

static void apply_full_bitmap(const uint8_t *bitmap_data, size_t len) {
    if (len < MATRIX_WIDTH * MATRIX_HEIGHT) return;
    size_t idx = 0;
    size_t out_idx = 0;
    for (uint32_t y = 0; y < MATRIX_HEIGHT; ++y) {
        for (uint32_t x = 0; x < MATRIX_WIDTH; ++x) {
            const uint8_t mask = bitmap_data[idx++];
            s_raw_rgb888[out_idx++] = (mask & 0x01) ? 255 : 0;
            s_raw_rgb888[out_idx++] = (mask & 0x02) ? 255 : 0;
            s_raw_rgb888[out_idx++] = (mask & 0x04) ? 255 : 0;
        }
    }
    s_rebuild_all_dirty = true;
    s_rx_frame_counter++;
}

static inline uint8_t linear14_to_srgb8(uint16_t v14, float inv_scale) {
    float lin = ((float)v14 / (float)GRAY_MAX) * inv_scale;
    if (lin <= 0.0f) return 0;
    if (lin >= 1.0f) return 255;
    float s = (lin <= 0.0031308f)
        ? (lin * 12.92f)
        : (1.055f * powf(lin, 1.0f / 2.4f) - 0.055f);
    int out = (int)(s * 255.0f + 0.5f);
    if (out < 0) out = 0;
    if (out > 255) out = 255;
    return (uint8_t)out;
}

static void reconstruct_rgb_from_gray(float cur_bright_factor) {
    const float inv_scale = (cur_bright_factor > 0.01f) ? (1.0f / cur_bright_factor) : 1.0f;
    size_t out_idx = 0;
    for (uint32_t y = 0; y < MATRIX_HEIGHT; ++y) {
        const uint32_t line = y % 32;
        const bool is_bottom = ((y % 64) >= 32);
        const uint32_t lane = is_bottom ? 3 : 0;
        for (uint32_t x = 0; x < MATRIX_WIDTH; ++x) {
            const uint32_t col = x % 16;
            const uint32_t ch = (y < 64) ? (8 + (x / 16)) : (x / 16);
            s_raw_rgb888[out_idx++] = linear14_to_srgb8(grayFrame[line][col][ch][lane + 0], inv_scale);
            s_raw_rgb888[out_idx++] = linear14_to_srgb8(grayFrame[line][col][ch][lane + 1], inv_scale);
            s_raw_rgb888[out_idx++] = linear14_to_srgb8(grayFrame[line][col][ch][lane + 2], inv_scale);
        }
    }
}

static void load_rgb_from_legacy_active_frame(const uint32_t *legacy_frame, bool is_progmem) {
    size_t out_idx = 0;
    for (uint32_t y = 0; y < MATRIX_HEIGHT; ++y) {
        const uint32_t line = y % 32;
        const bool is_bottom = ((y % 64) >= 32);
        const uint32_t red_pin   = is_bottom ? PIN_R2 : PIN_R1;
        const uint32_t green_pin = is_bottom ? PIN_G2 : PIN_G1;
        const uint32_t blue_pin  = is_bottom ? PIN_B2 : PIN_B1;
        for (uint32_t x = 0; x < MATRIX_WIDTH; ++x) {
            const uint32_t col = x % 16;
            const uint32_t ch = (y < 64) ? (8 + (x / 16)) : (x / 16);
            const size_t offset = (line * 16 + col) * CHAINED_CHIPS + ch;
            const uint32_t mask = is_progmem ? pgm_read_dword(&legacy_frame[offset]) : legacy_frame[offset];
            s_raw_rgb888[out_idx++] = (mask & (1UL << red_pin)) ? 255 : 0;
            s_raw_rgb888[out_idx++] = (mask & (1UL << green_pin)) ? 255 : 0;
            s_raw_rgb888[out_idx++] = (mask & (1UL << blue_pin)) ? 255 : 0;
        }
    }
}

// ---------------- 16-bit DMA Stream & Control Packing ----------------
static void pack_control_waveforms() {
    for (int i = 0; i < 32; ++i) {
        s_head_suffix_w4[i]  = (i < 12) ? (BIT_DCK | ((i < 4)  ? BIT_OE : 0)) : 0;
        s_head_suffix_w12[i] = (i < 20) ? (BIT_DCK | ((i < 12) ? BIT_OE : 0)) : 0;
    }
    for (int i = 0; i < 24; ++i) {
        s_head_step_next[i] = BIT_DCK;
    }
    for (int i = 0; i < 48; ++i) {
        // Strict DP32020A Row-0 pulse: >=1000ns DIN=1 setup (20 clks), >=1000ns DIN=1 while DCK=1 (20 clks)
        s_head_step_row0[i] = ((i < 40) ? BIT_DIN : 0) | ((i >= 20) ? BIT_DCK : 0);
    }
    memset(s_dwell_zero_buf, 0, sizeof(s_dwell_zero_buf));

    // Keep DCK=1 (PMOS blanked) across the 3-clock VSYNC pulse and >=16 settling clocks before Row-0 data
    for (int i = 0; i < 24; ++i) {
        s_vsync_buf[i] = BIT_DCK | ((i >= 2 && i <= 4) ? BIT_LAT : 0);
    }
}

static void pack_dma_line(uint32_t line) {
    if (line >= ROWS) return;
    uint32_t idx = 0;
    for (uint32_t col = 0; col < 16; ++col) {
        for (uint32_t ch = 0; ch < 16; ++ch) {
            uint16_t r1 = grayFrame[line][col][ch][0];
            uint16_t g1 = grayFrame[line][col][ch][1];
            uint16_t b1 = grayFrame[line][col][ch][2];
            uint16_t r2 = grayFrame[line][col][ch][3];
            uint16_t g2 = grayFrame[line][col][ch][4];
            uint16_t b2 = grayFrame[line][col][ch][5];

            for (int bit = 15; bit >= 0; --bit) {
                uint16_t m = (1u << bit);
                uint8_t w = 0; // DCK=0 during shift in source; fill_dma_bank forces DCK=1
                if (r1 & m) w |= BIT_R1;
                if (g1 & m) w |= BIT_G1;
                if (b1 & m) w |= BIT_B1;
                if (r2 & m) w |= BIT_R2;
                if (g2 & m) w |= BIT_G2;
                if (b2 & m) w |= BIT_B2;

                if (ch == 15 && bit == 0) {
                    w |= BIT_LAT;
                }
                s_shift_buf[line][idx++] = w;
            }
        }
    }
}

static void pack_dma_stream() {
    for (uint32_t line = 0; line < ROWS; ++line) {
        pack_dma_line(line);
    }
}

static inline void __attribute__((always_inline)) IRAM_ATTR fill_dma_bank(uint32_t bank, uint32_t row) {
    const uint32_t mode = s_scan_mode;
    const uint32_t  dck_or = BIT_DCK | (BIT_DCK << 16);
    const uint32_t *src32  = (const uint32_t *)s_shift_buf[row];
    uint32_t       *dst32  = (uint32_t *)s_dma_bank[bank];
    for (uint32_t k = 0; k < (BANK_CLKS >> 2); ++k) {
        const uint32_t v = src32[k];
        dst32[k * 2 + 0] = (v & 0x000000FFu) | ((v & 0x0000FF00u) << 8) | dck_or;
        dst32[k * 2 + 1] = ((v >> 16) & 0x000000FFu) | ((v >> 8) & 0x00FF0000u) | dck_or;
    }

    // Strict 1:1 OE (ROW) -> DCK lock: w12 on row 0 (right after VSYNC), w4 on all remaining rows
    s_extra_desc[bank].buf    = (uint8_t *)((row == 0) ? s_head_suffix_w12 : s_head_suffix_w4);
    s_extra_desc[bank].size   = sizeof(s_head_suffix_w4);
    s_extra_desc[bank].length = sizeof(s_head_suffix_w4);

    // Total static DCK=0 dwell per Shift row: 4000 (77 Hz), 2012 (101.7 Hz), or 600 (Pure-Glow Pass 0)
    uint32_t target_dwell = 4000u;
    if (mode == SCAN_MODE_101HZ) target_dwell = 2012u;
    else if (mode == SCAN_MODE_PUREGLOW_100HZ) target_dwell = 600u;

    const uint32_t pre_dck0   = (row == 0) ? 12u : 20u;
    const bool wraps_row0     = (row == ROWS - 1u);
    const uint32_t post_dck0  = wraps_row0 ? 20u : 0u;
    const uint32_t dwell_clks = target_dwell - pre_dck0 - post_dck0;

    // Split across two chained descriptors so each stays <= 3988 B (< 4095 B GDMA descriptor limit)
    const uint32_t d_a = (dwell_clks >> 1) & ~1u;
    const uint32_t d_b = dwell_clks - d_a;
    s_dwell_a_desc[bank].size   = d_a * sizeof(uint16_t);
    s_dwell_a_desc[bank].length = d_a * sizeof(uint16_t);
    s_dwell_b_desc[bank].size   = d_b * sizeof(uint16_t);
    s_dwell_b_desc[bank].length = d_b * sizeof(uint16_t);

    s_bank_sw_desc[bank].buf    = (uint8_t *)(wraps_row0 ? s_head_step_row0 : s_head_step_next);
    s_bank_sw_desc[bank].size   = wraps_row0 ? sizeof(s_head_step_row0) : sizeof(s_head_step_next);
    s_bank_sw_desc[bank].length = wraps_row0 ? sizeof(s_head_step_row0) : sizeof(s_head_step_next);

    if (wraps_row0) {
        if (mode == SCAN_MODE_PUREGLOW_100HZ && s_glow_total_passes >= 2u) {
            s_bank_sw_desc[bank].qe.stqe_next = &s_pg_w4_desc[0][0]; // Zero-ISR static Pure-Glow chain
        } else {
            s_bank_sw_desc[bank].qe.stqe_next = &s_desc_vsync;
            s_vsync_armed_cnt++;
        }
    } else {
        s_bank_sw_desc[bank].qe.stqe_next = &s_bank_data_desc[bank ^ 1u][0];
    }
}

// ---------------- Ping-Pong GDMA Bank Refill ISR (Core 1 IRAM) ----------------
static IRAM_ATTR bool on_gdma_trans_eof(gdma_channel_handle_t dma_chan, gdma_event_data_t *event_data, void *user_data) {
    const uint32_t t0 = esp_cpu_get_ccount();
    const intptr_t addr = event_data->tx_eof_desc_addr;
    if (addr == (intptr_t)&s_bank_sw_desc[0]) {
        const uint32_t row = s_bank0_next_row;
        s_bank0_next_row = (row + 2u) & (ROWS - 1u);
        fill_dma_bank(0, row);
        s_isr_bank0_cnt++;
    } else if (addr == (intptr_t)&s_bank_sw_desc[1]) {
        const uint32_t row = s_bank1_next_row;
        s_bank1_next_row = (row + 2u) & (ROWS - 1u);
        fill_dma_bank(1, row);
        if (row == 1u && !(s_scan_mode == SCAN_MODE_PUREGLOW_100HZ && s_glow_total_passes >= 2u)) {
            s_frame_counter++;
        }
        s_isr_bank1_cnt++;
    } else {
        // End of static Pure-Glow chain (Pass P-1, Row 31 -> VSYNC)
        s_frame_counter++;
        s_vsync_armed_cnt++;
    }
    s_fill_us = (esp_cpu_get_ccount() - t0) / 240;
    return false;
}

// ---------------- PCNT Hardware Frequency Counter ----------------
static int16_t s_self_test_pulses = 0;

static void init_pcnt_diagnostics() {
    pcnt_config_t pcnt_config_clk = {
        .pulse_gpio_num = PIN_CLK,
        .ctrl_gpio_num = -1,
        .lctrl_mode = PCNT_MODE_KEEP,
        .hctrl_mode = PCNT_MODE_KEEP,
        .pos_mode = PCNT_COUNT_INC,
        .neg_mode = PCNT_COUNT_DIS,
        .counter_h_lim = 32767,
        .counter_l_lim = -32768,
        .unit = PCNT_UNIT_0,
        .channel = PCNT_CHANNEL_0,
    };
    pcnt_unit_config(&pcnt_config_clk);
    pcnt_counter_pause(PCNT_UNIT_0);
    pcnt_counter_clear(PCNT_UNIT_0);
    pcnt_counter_resume(PCNT_UNIT_0);
}

static void pcnt_self_test() {
    gpio_set_direction((gpio_num_t)PIN_CLK, GPIO_MODE_INPUT_OUTPUT);
    esp_rom_gpio_connect_in_signal(PIN_CLK, PCNT_SIG_CH0_IN0_IDX, false);
    PIN_INPUT_ENABLE(IO_MUX_GPIO41_REG);
    pcnt_counter_clear(PCNT_UNIT_0);
    for (int i = 0; i < 1000; ++i) CLK_PULSE();
    pcnt_get_counter_value(PCNT_UNIT_0, &s_self_test_pulses);
}

// ---------------- LCD_CAM 16-bit 1:1 OE/DCK Ping-Pong Pipeline ----------------
static inline void set_desc(lldesc_t *d, void *buf, uint32_t bytes, lldesc_t *next, bool eof = false) {
    d->size   = bytes;
    d->length = bytes;
    d->offset = 0;
    d->sosf   = 0;
    d->eof    = eof ? 1 : 0;
    d->owner  = 1;
    d->buf    = (uint8_t *)buf;
    d->qe.stqe_next = next;
}

static void build_mode6_descriptors() {
    // Strict K=1 (1:1 OE/DCK) Ping-Pong S-PWM with chained dwell descriptors (< 4095 B per descriptor)
    const uint32_t chunk_bytes = CHUNK_CLKS * sizeof(uint16_t);
    for (uint32_t b = 0; b < 2; ++b) {
        for (uint32_t s = 0; s < BANK_SLICES; ++s) {
            lldesc_t *next_d = (s == BANK_SLICES - 1)
                ? &s_extra_desc[b]
                : &s_bank_data_desc[b][s + 1];
            set_desc(&s_bank_data_desc[b][s], &s_dma_bank[b][s * CHUNK_CLKS], chunk_bytes, next_d, false);
        }
        set_desc(&s_extra_desc[b], s_head_suffix_w4, sizeof(s_head_suffix_w4), &s_dwell_a_desc[b], false);
        set_desc(&s_dwell_a_desc[b], s_dwell_zero_buf, 1990u * sizeof(uint16_t), &s_dwell_b_desc[b], false);
        set_desc(&s_dwell_b_desc[b], s_dwell_zero_buf, 1990u * sizeof(uint16_t), &s_bank_sw_desc[b], false);
        set_desc(&s_bank_sw_desc[b], s_head_step_next, sizeof(s_head_step_next), &s_bank_data_desc[b ^ 1][0], true);
    }
    set_desc(&s_desc_vsync, s_vsync_buf, sizeof(s_vsync_buf), &s_bank_data_desc[0][0], false);

    // Static zero-ISR Pure-Glow descriptor chain (passes 1..PG_MAX_PASSES)
    const uint32_t pg_passes = (s_glow_total_passes >= 2u && s_glow_total_passes <= (PG_MAX_PASSES + 1u))
        ? (s_glow_total_passes - 1u)
        : 1u;
    const uint32_t dw_clks = (s_pure_glow_dwell >= 200u && s_pure_glow_dwell <= 2000u) ? (s_pure_glow_dwell & ~1u) : 520u;
    for (uint32_t p = 0; p < pg_passes; ++p) {
        for (uint32_t r = 0; r < ROWS; ++r) {
            const bool is_r31 = (r == ROWS - 1u);
            const bool is_end = (p == pg_passes - 1u) && is_r31;
            const uint32_t r_dw_clks = dw_clks - 20u - (is_r31 ? 20u : 0u);
            lldesc_t *next_d = is_end
                ? &s_desc_vsync
                : (is_r31 ? &s_pg_w4_desc[p + 1u][0] : &s_pg_w4_desc[p][r + 1u]);
            set_desc(&s_pg_w4_desc[p][r], s_head_suffix_w4, sizeof(s_head_suffix_w4), &s_pg_dw_desc[p][r], false);
            set_desc(&s_pg_dw_desc[p][r], s_dwell_zero_buf, r_dw_clks * sizeof(uint16_t), &s_pg_sw_desc[p][r], false);
            set_desc(&s_pg_sw_desc[p][r],
                     is_r31 ? (void *)s_head_step_row0 : (void *)s_head_step_next,
                     is_r31 ? sizeof(s_head_step_row0) : sizeof(s_head_step_next),
                     next_d,
                     is_end);
        }
    }

    set_desc(&s_desc_boot_pad, s_dwell_zero_buf, 64 * sizeof(uint16_t), &s_desc_boot_row0, false);
    set_desc(&s_desc_boot_row0, s_head_step_row0, sizeof(s_head_step_row0), &s_bank_data_desc[0][0], false);
    set_desc(&s_desc_boot_vsync, s_vsync_buf, sizeof(s_vsync_buf), &s_bank_data_desc[0][0], false);
    s_start_desc = &s_desc_boot_pad;
}

static void start_dma_ring(bool send_boot_vsync) {
    fill_dma_bank(0, 0);
    fill_dma_bank(1, 1);
    s_bank0_next_row = 2;
    s_bank1_next_row = 3;

    // Skip boot VSYNC when write_dp3356_reg() already opened the frame with VSYNC->PRE_ACT->WR_CFG
    s_desc_boot_row0.qe.stqe_next = send_boot_vsync ? &s_desc_boot_vsync : &s_bank_data_desc[0][0];

    gdma_start(s_dma_chan, (intptr_t)s_start_desc);
    LCD_CAM.lcd_user.lcd_update = 1;
    LCD_CAM.lcd_user.lcd_start = 1;
}

static void stop_dma_to_gpio() {
    if (LCD_CAM.lcd_user.lcd_start) {
        const uint32_t f0 = s_frame_counter;
        const uint32_t t0 = millis();
        while (s_frame_counter == f0 && (millis() - t0) < 35) {}
        esp_rom_delay_us(20); // Allow s_desc_vsync (24 clks = 1.2 us) to complete before halting LCD_CAM
        LCD_CAM.lcd_user.lcd_start = 0;
        gdma_stop(s_dma_chan);
        delay(2);
    }
    gdma_reset(s_dma_chan);

    GPIO.out_w1ts = (1UL << PIN_A); // Blank PMOS rows
    GPIO.out1_w1ts.val = CLK_MASK;
    GPIO.out1_w1tc.val = LAT_MASK;
    GPIO.out_w1tc = ALL_RGB_MASK | (1UL << PIN_OE) | (1UL << PIN_C);
    esp_rom_gpio_connect_out_signal(PIN_CLK, SIG_GPIO_OUT_IDX, false, false);
    for (int i = 0; i < 10; ++i) {
        esp_rom_gpio_connect_out_signal(data_pins[i], SIG_GPIO_OUT_IDX, false, false);
    }
    GPIO.out1_w1tc.val = CLK_MASK;
    esp_rom_delay_us(10);
}

static void restore_gpio_to_lcd_cam_and_start(bool send_boot_vsync = true) {
    // Purge DP32020A 32-stage shift register cleanly with DIN=0 while PMOS stays blanked on DCK pulses
    GPIO.out_w1tc = (1UL << PIN_C) | (1UL << PIN_A);
    esp_rom_delay_us(2);
    for (int i = 0; i < 40; ++i) {
        GPIO.out_w1ts = (1UL << PIN_A);
        esp_rom_delay_us(2);
        GPIO.out_w1tc = (1UL << PIN_A);
        esp_rom_delay_us(2);
    }

    // Match idle states (CLK=HIGH idle_edge=1, all DATA=LOW) and reset LCD_CAM + GDMA BEFORE reconnecting pins
    GPIO.out1_w1ts.val = CLK_MASK;
    GPIO.out1_w1tc.val = LAT_MASK;
    GPIO.out_w1tc = ALL_RGB_MASK | (1UL << PIN_OE) | (1UL << PIN_C) | (1UL << PIN_A);

    LCD_CAM.lcd_misc.lcd_afifo_reset = 1;
    LCD_CAM.lcd_misc.lcd_afifo_reset = 0;
    LCD_CAM.lcd_user.lcd_reset = 1;
    LCD_CAM.lcd_user.lcd_reset = 0;
    gdma_reset(s_dma_chan);

    esp_rom_gpio_connect_out_signal(PIN_CLK, LCD_PCLK_IDX, false, false);
    for (int i = 0; i < 10; ++i) {
        esp_rom_gpio_connect_out_signal(data_pins[i], sig_indices[i], false, false);
    }
    start_dma_ring(send_boot_vsync);
}

static void init_1reg_per_frame_clean();

static void switch_scan_mode(uint8_t mode, uint32_t total_passes = 0, uint32_t glow_dwell = 0) {
    if (mode != SCAN_MODE_101HZ && mode != SCAN_MODE_77HZ && mode != SCAN_MODE_PUREGLOW_100HZ) {
        mode = SCAN_MODE_PUREGLOW_100HZ;
    }
    if (total_passes >= 2u && total_passes <= 8u) {
        s_glow_total_passes = total_passes;
    }
    if (glow_dwell >= 300u && glow_dwell <= 2000u) {
        s_pure_glow_dwell = glow_dwell & ~1u;
    }
    const bool need_reg11_restore = (s_active_regs[12] != 0x1180);

    stop_dma_to_gpio();
    s_scan_mode = mode;
    s_slots_per_frame = (mode == SCAN_MODE_PUREGLOW_100HZ) ? (s_glow_total_passes * ROWS) : ROWS;
    build_mode6_descriptors();

    if (need_reg11_restore) {
        s_active_regs[12] = 0x1180;
        init_1reg_per_frame_clean();
    } else {
        restore_gpio_to_lcd_cam_and_start(true);
    }

    if (mode == SCAN_MODE_PUREGLOW_100HZ) {
        Serial.printf("[SCAN_MODE] #3 -> Pure-Glow 1:1 P=%lu (1 Shift + %lu Glow) dwell=%lu | REG11=0x%04X\n",
                      (unsigned long)s_glow_total_passes,
                      (unsigned long)(s_glow_total_passes - 1u),
                      (unsigned long)s_pure_glow_dwell,
                      s_active_regs[12]);
    } else {
        const char *label = (mode == SCAN_MODE_101HZ)
            ? "101.7 Hz (P=1 dwell=2012)"
            : "76.85 Hz (P=1 dwell=4000)";
        Serial.printf("[SCAN_MODE] #%u -> %s | REG11=0x%04X\n",
                      (unsigned int)s_scan_mode, label, s_active_regs[12]);
    }
}

static bool init_hardware_pipeline() {
    s_shift_buf = (uint8_t (*)[4096])heap_caps_malloc(
        ROWS * 4096 * sizeof(uint8_t), MALLOC_CAP_INTERNAL | MALLOC_CAP_8BIT);
    s_dma_bank = (uint16_t (*)[BANK_CLKS])heap_caps_malloc(
        2 * BANK_CLKS * sizeof(uint16_t), MALLOC_CAP_INTERNAL | MALLOC_CAP_DMA);
    if (!s_shift_buf || !s_dma_bank) {
        Serial.println("[FATAL] Internal DMA SRAM allocation failed!");
        return false;
    }
    Serial.printf("[MEM] s_shift_buf=0x%08X | s_dma_bank=0x%08X\n",
                  (unsigned int)s_shift_buf, (unsigned int)s_dma_bank);

    for (int i = 0; i < 10; ++i) {
        gpio_set_direction((gpio_num_t)data_pins[i], GPIO_MODE_OUTPUT);
        esp_rom_gpio_pad_select_gpio(data_pins[i]);
        esp_rom_gpio_connect_out_signal(data_pins[i], sig_indices[i], false, false);
        GPIO.func_out_sel_cfg[data_pins[i]].oen_sel = 1;
    }

    gpio_set_direction((gpio_num_t)PIN_CLK, GPIO_MODE_INPUT_OUTPUT);
    esp_rom_gpio_pad_select_gpio(PIN_CLK);
    esp_rom_gpio_connect_out_signal(PIN_CLK, LCD_PCLK_IDX, false, false);
    GPIO.func_out_sel_cfg[PIN_CLK].oen_sel = 1;
    esp_rom_gpio_connect_in_signal(PIN_CLK, PCNT_SIG_CH0_IN0_IDX, false);
    PIN_INPUT_ENABLE(IO_MUX_GPIO41_REG);

    periph_module_enable(PERIPH_LCD_CAM_MODULE);
    periph_module_reset(PERIPH_LCD_CAM_MODULE);

    // 20.00 MHz PCLK (PLL160M / 8) -> exact 1000ns DP32020A Row-0 spec, 101.71 Hz 1-pass S-PWM
    LCD_CAM.lcd_clock.val = 0;
    LCD_CAM.lcd_clock.clk_en = 1;
    LCD_CAM.lcd_clock.lcd_clk_sel = 3;
    LCD_CAM.lcd_clock.lcd_clkm_div_num = 8;
    LCD_CAM.lcd_clock.lcd_clkm_div_b = 0;
    LCD_CAM.lcd_clock.lcd_clkm_div_a = 1;
    LCD_CAM.lcd_clock.lcd_clk_equ_sysclk = 1;
    LCD_CAM.lcd_clock.lcd_clkcnt_n = 1;
    LCD_CAM.lcd_clock.lcd_ck_idle_edge = 1;
    LCD_CAM.lcd_clock.lcd_ck_out_edge = 0;

    LCD_CAM.lcd_ctrl.val = 0;
    LCD_CAM.lcd_ctrl2.val = 0;
    LCD_CAM.lcd_user.val = 0;
    LCD_CAM.lcd_user.lcd_2byte_en = 1; // 16-bit parallel i80 mode
    LCD_CAM.lcd_user.lcd_byte_order = 0;
    LCD_CAM.lcd_user.lcd_bit_order = 0;
    LCD_CAM.lcd_user.lcd_dout = 1;
    LCD_CAM.lcd_user.lcd_always_out_en = 1;
    LCD_CAM.lcd_misc.val = 0;
    LCD_CAM.lcd_misc.lcd_bk_en = 1;

    gdma_channel_alloc_config_t alloc_config = {};
    alloc_config.direction = GDMA_CHANNEL_DIRECTION_TX;
    gdma_new_channel(&alloc_config, &s_dma_chan);
    gdma_connect(s_dma_chan, GDMA_MAKE_TRIGGER(GDMA_TRIG_PERIPH_LCD, 0));

    gdma_strategy_config_t strategy = {
        .owner_check = false,
        .auto_update_desc = false
    };
    gdma_apply_strategy(s_dma_chan, &strategy);

    gdma_tx_event_callbacks_t cbs = {
        .on_trans_eof = on_gdma_trans_eof,
    };
    gdma_register_tx_event_callbacks(s_dma_chan, &cbs, NULL);

    build_mode6_descriptors();
    return true;
}

static void init_1reg_per_frame_clean() {
    for (int i = 0; i < 13; ++i) {
        stop_dma_to_gpio();
        if (i == 0) dp3364_init();
        write_dp3356_reg(s_active_regs[i]);
        restore_gpio_to_lcd_cam_and_start(false);
        delay(30); // >= 2 full frames at 77 Hz (13.0 ms/frame) per DP3265S spec
    }
}

static void apply_boost_hardware(bool enable_boost) {
    // Glitch-free Base <-> Boost switching via 14-bit S-PWM gamma scaling (capped at MAX_SAFE_SCALE)
    s_boost_enabled = enable_boost;
    s_rebuild_all_dirty = true;
    Serial.printf("[POWER_MODE] %s (scale=%.2f cap=%.2f REG08=0x%04X)\n",
                  s_boost_enabled ? "BOOST" : "BASE",
                  get_active_mode_scale(s_boost_enabled),
                  MAX_SAFE_SCALE,
                  s_active_regs[6]);
}

// ---------------- Wi-Fi SoftAP & WebSocket ----------------
AsyncWebServer server(80);
AsyncWebSocket ws("/ws");

#define WIFI_AP_SSID               "matrix 128x128"
#define WIFI_AP_PASSWORD           "123456788"
#define WIFI_SSID_FILE             "/wifi_ssid.txt"
#define WIFI_PASS_FILE             "/wifi_pass.txt"
#define WIFI_CONNECT_TIMEOUT_MS    15000UL
#define WIFI_RETRY_INTERVAL_MS     30000UL
#define WIFI_CONFIG_APPLY_DELAY_MS 1200UL
#define WIFI_AP_GRACE_MS           60000UL
#define WIFI_AP_HOLD_MS            120000UL

static portMUX_TYPE s_wifi_mux = portMUX_INITIALIZER_UNLOCKED;
static char s_sta_ssid[33] = {0};
static char s_sta_pass[65] = {0};
static char s_sta_ip[16] = {0};
static volatile bool s_wifi_configured = false;
static volatile bool s_wifi_connecting = false;
static volatile bool s_wifi_connected = false;
static volatile bool s_wifi_failed = false;
static volatile int s_wifi_rssi = 0;
static uint32_t s_wifi_connect_started_ms = 0;
static uint32_t s_wifi_retry_at_ms = 0;
static bool s_ap_sta_mode = false;
static bool s_littlefs_ready = false;
static bool s_ap_enabled = false;
static bool s_wifi_ap_off_requested = false;
static uint32_t s_ap_grace_until_ms = 0;

static volatile bool s_wifi_config_pending = false;
static volatile uint32_t s_wifi_config_apply_at_ms = 0;
static char s_wifi_pending_ssid[33] = {0};
static char s_wifi_pending_pass[65] = {0};
static volatile bool s_wifi_clear_pending = false;

static void wifi_copy(char *destination, size_t size, const char *source) {
    if (!destination || size == 0) return;
    if (!source) source = "";
    strncpy(destination, source, size - 1);
    destination[size - 1] = 0;
}

static String wifi_json_escape(const String &value) {
    String result;
    result.reserve(value.length() + 8);
    for (size_t i = 0; i < value.length(); ++i) {
        char character = value[i];
        if (character == '"' || character == '\\') {
            result += '\\';
            result += character;
        } else if (character == '\n') {
            result += "\\n";
        } else if (character == '\r') {
            result += "\\r";
        } else if (character == '\t') {
            result += "\\t";
        } else if ((uint8_t)character < 0x20) {
            char encoded[7];
            snprintf(encoded, sizeof(encoded), "\\u%04x", (uint8_t)character);
            result += encoded;
        } else {
            result += character;
        }
    }
    return result;
}

static void load_wifi_credentials() {
    char ssid[33] = {0};
    char pass[65] = {0};

    if (!s_littlefs_ready) {
        s_wifi_configured = false;
        s_wifi_connected = false;
        s_wifi_connecting = false;
        s_wifi_failed = false;
        s_wifi_rssi = 0;
        Serial.println("[WIFI] LittleFS unavailable, credentials not loaded");
        return;
    }

    if (LittleFS.exists(WIFI_SSID_FILE)) {
        File file = LittleFS.open(WIFI_SSID_FILE, "r");
        if (file) {
            String value = file.readString();
            file.close();
            while (value.length() > 0 && (value.endsWith("\n") || value.endsWith("\r"))) {
                value.remove(value.length() - 1);
            }
            if (value.length() <= 32) wifi_copy(ssid, sizeof(ssid), value.c_str());
        }
    }
    if (LittleFS.exists(WIFI_PASS_FILE)) {
        File file = LittleFS.open(WIFI_PASS_FILE, "r");
        if (file) {
            String value = file.readString();
            file.close();
            while (value.length() > 0 && (value.endsWith("\n") || value.endsWith("\r"))) {
                value.remove(value.length() - 1);
            }
            if (value.length() <= 64) wifi_copy(pass, sizeof(pass), value.c_str());
        }
    }

    portENTER_CRITICAL(&s_wifi_mux);
    wifi_copy(s_sta_ssid, sizeof(s_sta_ssid), ssid);
    wifi_copy(s_sta_pass, sizeof(s_sta_pass), pass);
    s_sta_ip[0] = 0;
    portEXIT_CRITICAL(&s_wifi_mux);

    s_wifi_configured = ssid[0] != 0;
    s_wifi_connected = false;
    s_wifi_connecting = false;
    s_wifi_failed = false;
    s_wifi_rssi = 0;
    Serial.printf("[WIFI] credentials %s (ssid=\"%s\")\n",
                  s_wifi_configured ? "loaded" : "not configured", ssid);
}

static void save_wifi_credentials(const char *ssid, const char *pass) {
    if (!s_littlefs_ready) {
        Serial.println("[WIFI] LittleFS unavailable, credentials not saved");
        return;
    }
    stop_dma_to_gpio();
    File ssid_file = LittleFS.open(WIFI_SSID_FILE, "w");
    if (ssid_file) {
        ssid_file.print(ssid);
        ssid_file.close();
    }
    File pass_file = LittleFS.open(WIFI_PASS_FILE, "w");
    if (pass_file) {
        pass_file.print(pass);
        pass_file.close();
    }
    restore_gpio_to_lcd_cam_and_start();
    Serial.printf("[WIFI] credentials saved (ssid=\"%s\")\n", ssid);
}

static void clear_wifi_credentials_files() {
    if (!s_littlefs_ready) return;
    stop_dma_to_gpio();
    if (LittleFS.exists(WIFI_SSID_FILE)) LittleFS.remove(WIFI_SSID_FILE);
    if (LittleFS.exists(WIFI_PASS_FILE)) LittleFS.remove(WIFI_PASS_FILE);
    restore_gpio_to_lcd_cam_and_start();
    Serial.println("[WIFI] credentials cleared");
}

static bool enable_ap() {
    if (s_ap_enabled) {
        s_wifi_ap_off_requested = false;
        return true;
    }
    const bool ok = WiFi.softAP(WIFI_AP_SSID, WIFI_AP_PASSWORD);
    s_ap_enabled = ok;
    if (ok) {
        s_wifi_ap_off_requested = false;
        Serial.printf("[WIFI] AP enabled IP=%s\n", WiFi.softAPIP().toString().c_str());
    } else {
        Serial.println("[WIFI] AP enable FAILED");
    }
    return ok;
}

static bool disable_ap() {
    if (!s_ap_enabled) return true;
    const bool ok = WiFi.enableAP(false);
    if (ok) {
        s_ap_enabled = false;
        server.end();
        server.begin();
        Serial.println("[WIFI] AP disabled (STA-only), server rebound");
    } else {
        Serial.println("[WIFI] AP disable FAILED");
    }
    return ok;
}

static void start_sta_connect() {
    if (!s_ap_sta_mode || !s_wifi_configured) return;

    char ssid[33];
    char pass[65];
    portENTER_CRITICAL(&s_wifi_mux);
    wifi_copy(ssid, sizeof(ssid), s_sta_ssid);
    wifi_copy(pass, sizeof(pass), s_sta_pass);
    portEXIT_CRITICAL(&s_wifi_mux);
    if (!ssid[0]) return;

    WiFi.disconnect(false, false);
    WiFi.begin(ssid, pass[0] ? pass : nullptr);

    portENTER_CRITICAL(&s_wifi_mux);
    s_sta_ip[0] = 0;
    portEXIT_CRITICAL(&s_wifi_mux);

    s_wifi_connecting = true;
    s_wifi_connected = false;
    s_wifi_failed = false;
    s_wifi_rssi = 0;
    s_wifi_connect_started_ms = millis();
    Serial.printf("[WIFI] STA connecting to \"%s\"\n", ssid);
}

static void service_wifi() {
    const uint32_t now = millis();

    if (s_wifi_config_pending && (int32_t)(now - s_wifi_config_apply_at_ms) >= 0) {
        char ssid[33];
        char pass[65];
        portENTER_CRITICAL(&s_wifi_mux);
        wifi_copy(ssid, sizeof(ssid), s_wifi_pending_ssid);
        wifi_copy(pass, sizeof(pass), s_wifi_pending_pass);
        s_wifi_config_pending = false;
        s_wifi_clear_pending = false;
        portEXIT_CRITICAL(&s_wifi_mux);

        save_wifi_credentials(ssid, pass);

        portENTER_CRITICAL(&s_wifi_mux);
        wifi_copy(s_sta_ssid, sizeof(s_sta_ssid), ssid);
        wifi_copy(s_sta_pass, sizeof(s_sta_pass), pass);
        s_sta_ip[0] = 0;
        portEXIT_CRITICAL(&s_wifi_mux);

        s_wifi_configured = true;
        s_wifi_connected = false;
        s_wifi_connecting = false;
        s_wifi_failed = false;
        s_wifi_retry_at_ms = now;
        enable_ap();
        s_ap_grace_until_ms = 0;
        start_sta_connect();
    }

    if (s_wifi_clear_pending) {
        s_wifi_clear_pending = false;
        clear_wifi_credentials_files();

        portENTER_CRITICAL(&s_wifi_mux);
        s_sta_ssid[0] = 0;
        s_sta_pass[0] = 0;
        s_sta_ip[0] = 0;
        portEXIT_CRITICAL(&s_wifi_mux);

        s_wifi_configured = false;
        s_wifi_connected = false;
        s_wifi_connecting = false;
        s_wifi_failed = false;
        s_wifi_rssi = 0;
        WiFi.disconnect(false, false);
        enable_ap();
        s_ap_grace_until_ms = 0;
        Serial.println("[WIFI] STA disabled");
    }

    static uint32_t last_check_ms = 0;
    if (now - last_check_ms < 250) return;
    last_check_ms = now;

    if (!s_wifi_configured) return;
    if (!s_ap_sta_mode) {
        s_wifi_failed = true;
        return;
    }

    if (WiFi.status() == WL_CONNECTED) {
        if (!s_wifi_connected) {
            String ip = WiFi.localIP().toString();
            portENTER_CRITICAL(&s_wifi_mux);
            wifi_copy(s_sta_ip, sizeof(s_sta_ip), ip.c_str());
            portEXIT_CRITICAL(&s_wifi_mux);
            s_wifi_connected = true;
            s_wifi_connecting = false;
            s_wifi_failed = false;
            if (s_wifi_ap_off_requested) {
                s_ap_grace_until_ms = 0;
            } else {
                enable_ap();
                s_ap_grace_until_ms = now + WIFI_AP_GRACE_MS;
            }
            Serial.printf("[WIFI] STA connected IP=%s\n", ip.c_str());
        }
        s_wifi_rssi = WiFi.RSSI();
        if (s_ap_enabled && s_ap_grace_until_ms != 0
                && (int32_t)(now - s_ap_grace_until_ms) >= 0) {
            if (disable_ap()) {
                s_wifi_ap_off_requested = true;
                s_ap_grace_until_ms = 0;
            } else {
                s_ap_grace_until_ms = now + 5000;
            }
        }
        return;
    }

    if (s_wifi_connected) {
        s_wifi_connected = false;
        s_wifi_connecting = false;
        portENTER_CRITICAL(&s_wifi_mux);
        s_sta_ip[0] = 0;
        portEXIT_CRITICAL(&s_wifi_mux);
        s_wifi_rssi = 0;
        s_wifi_retry_at_ms = now + 2000;
        if (!s_wifi_ap_off_requested) {
            enable_ap();
        }
        s_ap_grace_until_ms = 0;
        Serial.println("[WIFI] STA disconnected");
    }

    if (s_wifi_connecting) {
        if (now - s_wifi_connect_started_ms > WIFI_CONNECT_TIMEOUT_MS) {
            s_wifi_connecting = false;
            s_wifi_failed = true;
            s_wifi_retry_at_ms = now + WIFI_RETRY_INTERVAL_MS;
            WiFi.disconnect(false, false);
            enable_ap();
            s_ap_grace_until_ms = 0;
            Serial.println("[WIFI] STA connect timeout");
        }
        return;
    }

    if ((int32_t)(now - s_wifi_retry_at_ms) >= 0) {
        start_sta_connect();
    }
}

static const AsyncWebParameter *wifi_parameter(AsyncWebServerRequest *request, const char *name) {
    const AsyncWebParameter *parameter = request->getParam(name, true);
    if (!parameter) parameter = request->getParam(name);
    return parameter;
}

static void wifi_error(AsyncWebServerRequest *request, int code, const char *error) {
    request->send(code, "application/json",
                  String("{\"ok\":false,\"error\":\"") + error + "\"}");
}

static void handle_wifi_status(AsyncWebServerRequest *request) {
    char ssid[33];
    char ip[16];
    bool configured;
    bool connected;
    bool connecting;
    bool failed;
    int rssi;

    portENTER_CRITICAL(&s_wifi_mux);
    wifi_copy(ssid, sizeof(ssid), s_sta_ssid);
    wifi_copy(ip, sizeof(ip), s_sta_ip);
    configured = s_wifi_configured;
    connected = s_wifi_connected;
    connecting = s_wifi_connecting;
    failed = s_wifi_failed;
    rssi = s_wifi_rssi;
    portEXIT_CRITICAL(&s_wifi_mux);

    const String ap_ip = WiFi.softAPIP().toString();
    const String json = String("{\"ok\":true,\"ap_ssid\":\"") +
        wifi_json_escape(String(WIFI_AP_SSID)) +
        "\",\"ap_ip\":\"" + wifi_json_escape(ap_ip) +
        "\",\"configured\":" + (configured ? "true" : "false") +
        ",\"connected\":" + (connected ? "true" : "false") +
        ",\"connecting\":" + (connecting ? "true" : "false") +
        ",\"failed\":" + (failed ? "true" : "false") +
        ",\"ssid\":\"" + wifi_json_escape(String(ssid)) +
        "\",\"ip\":\"" + wifi_json_escape(String(ip)) +
        "\",\"rssi\":" + String(rssi) + "}";
    request->send(200, "application/json", json);
}

static void handle_wifi_config(AsyncWebServerRequest *request) {
    const AsyncWebParameter *ssid_param = wifi_parameter(request, "ssid");
    if (!ssid_param) {
        wifi_error(request, 400, "ssid_required");
        return;
    }
    const AsyncWebParameter *pass_param = wifi_parameter(request, "pass");
    const String ssid = ssid_param->value();
    const String pass = pass_param ? pass_param->value() : String();

    if (ssid.length() == 0) {
        wifi_error(request, 400, "ssid_required");
        return;
    }
    if (ssid.length() > 32) {
        wifi_error(request, 400, "ssid_too_long");
        return;
    }
    if (pass.length() > 0 && (pass.length() < 8 || pass.length() > 63)) {
        wifi_error(request, 400, "password_length");
        return;
    }
    if (!s_ap_sta_mode) {
        wifi_error(request, 503, "sta_unavailable");
        return;
    }

    portENTER_CRITICAL(&s_wifi_mux);
    wifi_copy(s_wifi_pending_ssid, sizeof(s_wifi_pending_ssid), ssid.c_str());
    wifi_copy(s_wifi_pending_pass, sizeof(s_wifi_pending_pass), pass.c_str());
    s_wifi_config_pending = true;
    s_wifi_clear_pending = false;
    s_wifi_config_apply_at_ms = millis() + WIFI_CONFIG_APPLY_DELAY_MS;
    portEXIT_CRITICAL(&s_wifi_mux);

    const String json = String("{\"ok\":true,\"connecting\":true,\"ssid\":\"") +
        wifi_json_escape(ssid) + "\"}";
    request->send(200, "application/json", json);
}

static void handle_wifi_clear(AsyncWebServerRequest *request) {
    s_wifi_clear_pending = true;
    s_wifi_config_pending = false;
    request->send(200, "application/json", "{\"ok\":true}");
}

static bool allocate_psram_buffers() {
    grayFrame = (uint16_t (*)[16][CHAINED_CHIPS][6])ps_malloc(GRAY_FRAME_BYTES);
    s_frame_recv_buf = (uint8_t *)ps_malloc(FRAME_PACKET_BYTES);
    s_raw_rgb888 = (uint8_t *)ps_malloc(RAW_RGB_BYTES);
    if (s_raw_rgb888) memset(s_raw_rgb888, 0, RAW_RGB_BYTES);
    return grayFrame && s_frame_recv_buf && s_raw_rgb888;
}

static void send_client_sync(AsyncWebSocketClient *client) {
    if (!client) return;
    if (LittleFS.exists("/boot_mode.txt")) {
        File mode_file = LittleFS.open("/boot_mode.txt", "r");
        if (mode_file) {
            String mode = mode_file.readStringUntil('\n');
            mode.trim();
            mode_file.close();
            if (mode.length() > 0) client->text("BOOT_MODE:" + mode);
        }
    }
    client->text("BOOT_BRIGHT:" + String(s_display_brightness_pct));
    client->text("BOOT_BOOST:" + String(s_boost_enabled ? 1 : 0));
}

static void onWsEvent(AsyncWebSocket *socket, AsyncWebSocketClient *client,
                      AwsEventType type, void *arg, uint8_t *data, size_t len) {
    if (type == WS_EVT_CONNECT) {
        digitalWrite(ONBOARD_LED, LOW);
        delayMicroseconds(50);
        digitalWrite(ONBOARD_LED, HIGH);
        send_client_sync(client);
        return;
    }

    if (type != WS_EVT_DATA) return;
    AwsFrameInfo *info = (AwsFrameInfo *)arg;
    if (info->opcode != WS_BINARY) return;

    // 0x06 [pct]: Screen hardware brightness slider (5..100%)
    if (info->index == 0 && info->final && len >= 2 && data[0] == 0x06) {
        uint8_t pct = data[1];
        if (pct < 5) pct = 5;
        if (pct > 100) pct = 100;
        if (s_display_brightness_pct != pct) {
            s_display_brightness_pct = pct;
            s_rebuild_all_dirty = true;
            ws.textAll("BOOT_BRIGHT:" + String(s_display_brightness_pct));
        }
        return;
    }

    // 0x07 [0|1]: Base (~4.0A) vs Boost (~4.6A) toggle
    if (info->index == 0 && info->final && len >= 2 && data[0] == 0x07) {
        s_target_boost_state = (data[1] != 0);
        s_boost_dirty = true;
        return;
    }

    // 0x01 [x, y, r, g, b]: Single live pixel
    if (info->len == 6 && info->index == 0 && info->final && len == 6 && data[0] == 0x01) {
        set_matrix_pixel(data[1], data[2], data[3], data[4], data[5]);
        return;
    }

    // 0x05 [w, h, 49152B RGB888]: Full 24-bit TrueColor frame
    if (info->len == FRAME_RGB_BYTES) {
        if (info->index == 0) s_frame_recv_idx = 0;
        if (info->index != s_frame_recv_idx || len > FRAME_PACKET_BYTES - s_frame_recv_idx) {
            Serial.printf("[WS_ERR] 0x05 align mismatch idx=%llu s_idx=%zu len=%zu\n",
                          info->index, s_frame_recv_idx, len);
            s_frame_recv_idx = 0;
            return;
        }
        memcpy(s_frame_recv_buf + s_frame_recv_idx, data, len);
        s_frame_recv_idx += len;
        if ((info->index + len) == info->len) {
            if (s_frame_recv_buf[0] == 0x05 &&
                s_frame_recv_buf[1] == MATRIX_WIDTH &&
                s_frame_recv_buf[2] == MATRIX_HEIGHT) {
                apply_full_rgb888(s_frame_recv_buf + 3, RAW_RGB_BYTES);
                Serial.printf("[WS_RX] Full RGB888 frame applied! rx=%lu\n", (unsigned long)s_rx_frame_counter);
            } else {
                Serial.printf("[WS_ERR] Bad 0x05 hdr: %02X %u %u\n",
                              s_frame_recv_buf[0], s_frame_recv_buf[1], s_frame_recv_buf[2]);
            }
            s_frame_recv_idx = 0;
        }
        return;
    }

    // 0x02 [w, h, 16384B]: Legacy 1-bit bitmap frame
    if (info->len == FRAME_LEGACY_BYTES) {
        if (info->index == 0) s_frame_recv_idx = 0;
        if (info->index != s_frame_recv_idx || len > FRAME_PACKET_BYTES - s_frame_recv_idx) {
            s_frame_recv_idx = 0;
            return;
        }
        memcpy(s_frame_recv_buf + s_frame_recv_idx, data, len);
        s_frame_recv_idx += len;
        if (info->final && s_frame_recv_idx == info->len) {
            if (s_frame_recv_buf[0] == 0x02 &&
                s_frame_recv_buf[1] == MATRIX_WIDTH &&
                s_frame_recv_buf[2] == MATRIX_HEIGHT) {
                apply_full_bitmap(s_frame_recv_buf + 3, 16384);
            }
            s_frame_recv_idx = 0;
        }
        return;
    }

    // 0x03 [mode_id]: Save current s_raw_rgb888 & brightness to LittleFS (executed in loop)
    if (info->index == 0 && info->final && len >= 1 && data[0] == 0x03) {
        s_save_mode_id = (len >= 2) ? data[1] : 1;
        s_save_requested = true;
    }
}

static void save_state_to_littlefs() {
    // Pause DMA cleanly during SPI Flash write so Ping-Pong stays synchronized
    stop_dma_to_gpio();
    bool ok = false;
    File rgb_file = LittleFS.open("/boot_rgb888.bin", "w");
    if (rgb_file) {
        size_t written = rgb_file.write(s_raw_rgb888, RAW_RGB_BYTES);
        rgb_file.close();
        ok = (written == RAW_RGB_BYTES);
    }
    const uint8_t m = s_save_mode_id;
    const char *mode = (m == 2) ? "text" : ((m == 3) ? "image" : "draw");
    File mode_file = LittleFS.open("/boot_mode.txt", "w");
    if (mode_file) {
        mode_file.println(mode);
        mode_file.close();
    }
    File bright_file = LittleFS.open("/boot_bright.txt", "w");
    if (bright_file) {
        bright_file.println(s_display_brightness_pct);
        bright_file.close();
    }
    // Remove legacy /boot_gray.bin so /boot_rgb888.bin stays canonical
    if (ok && LittleFS.exists("/boot_gray.bin")) {
        LittleFS.remove("/boot_gray.bin");
    }
    restore_gpio_to_lcd_cam_and_start();
    if (ok) ws.textAll("SAVED_OK");
    else ws.textAll("SAVE_ERR");
}

static void setup_wifi_server() {
    WiFi.persistent(false);
    s_ap_sta_mode = WiFi.mode(WIFI_AP_STA);
    if (!s_ap_sta_mode) {
        WiFi.mode(WIFI_AP);
        Serial.println("[WIFI] AP+STA unavailable, falling back to AP-only");
    }
    WiFi.setAutoReconnect(false);
    WiFi.setTxPower(WIFI_POWER_15dBm);
    const bool ap_ok = WiFi.softAP(WIFI_AP_SSID, WIFI_AP_PASSWORD);
    s_ap_enabled = ap_ok;
    s_ap_grace_until_ms = 0;
    Serial.printf("[WIFI] SoftAP %s IP=%s\n",
                  ap_ok ? "started" : "FAILED",
                  WiFi.softAPIP().toString().c_str());

    server.on("/", HTTP_GET, [](AsyncWebServerRequest *request) {
        AsyncWebServerResponse *response = request->beginResponse(
            200, "text/html", WEB_PAGE_GZIP, WEB_PAGE_GZIP_LEN);
        response->addHeader("Content-Encoding", "gzip");
        response->addHeader("Cache-Control", "no-cache, no-store, must-revalidate");
        response->addHeader("Pragma", "no-cache");
        response->addHeader("Expires", "0");
        request->send(response);
    });
    server.on("/status", HTTP_GET, [](AsyncWebServerRequest *request) {
        handle_wifi_status(request);
    });
    server.on("/wifi", HTTP_POST, [](AsyncWebServerRequest *request) {
        handle_wifi_config(request);
    });
    server.on("/wifi/clear", HTTP_POST, [](AsyncWebServerRequest *request) {
        handle_wifi_clear(request);
    });

    ws.onEvent(onWsEvent);
    server.addHandler(&ws);
    server.begin();
    Serial.println("[WIFI] HTTP/WS server started on AP and STA interfaces");

    if (s_ap_sta_mode && s_wifi_configured) {
        start_sta_connect();
    }
}

void setup() {
    setCpuFrequencyMhz(240);
    Serial.begin(115200);
    pinMode(ONBOARD_LED, OUTPUT);
    digitalWrite(ONBOARD_LED, HIGH);

    pinMode(PIN_R1, OUTPUT); pinMode(PIN_R2, OUTPUT);
    pinMode(PIN_G1, OUTPUT); pinMode(PIN_G2, OUTPUT);
    pinMode(PIN_B1, OUTPUT); pinMode(PIN_B2, OUTPUT);
    pinMode(PIN_CLK, OUTPUT);
    pinMode(PIN_LE,  OUTPUT);
    pinMode(PIN_OE,  OUTPUT);
    pinMode(PIN_A,   OUTPUT);
    pinMode(PIN_B,   OUTPUT);
    pinMode(PIN_C,   OUTPUT);

    digitalWrite(PIN_CLK, LOW);
    digitalWrite(PIN_LE,  LOW);
    digitalWrite(PIN_OE,  LOW);
    digitalWrite(PIN_A,   HIGH); // PMOS blanked on start
    digitalWrite(PIN_B,   LOW);
    digitalWrite(PIN_C,   LOW);
    GPIO.out_w1tc = ALL_RGB_MASK;

    if (!allocate_psram_buffers()) {
        Serial.println("[FATAL] PSRAM allocation failed! Enable QSPI PSRAM.");
        while (true) delay(1000);
    }

    init_pcnt_diagnostics();
    pcnt_self_test();

    if (!init_hardware_pipeline()) {
        while (true) delay(1000);
    }

    bool loaded_saved = false;
    s_littlefs_ready = LittleFS.begin(true);
    if (s_littlefs_ready) {
        if (LittleFS.exists("/boot_bright.txt")) {
            File bf = LittleFS.open("/boot_bright.txt", "r");
            if (bf) {
                int b = bf.parseInt();
                if (b >= 5 && b <= 100) s_display_brightness_pct = b;
                bf.close();
            }
        }
        const float bright_factor = (float)s_display_brightness_pct / 100.0f;
        build_gamma_table(bright_factor);

        if (LittleFS.exists("/boot_rgb888.bin")) {
            File rf = LittleFS.open("/boot_rgb888.bin", "r");
            if (rf) {
                if (rf.size() == RAW_RGB_BYTES) {
                    loaded_saved = (rf.read(s_raw_rgb888, RAW_RGB_BYTES) == RAW_RGB_BYTES);
                }
                rf.close();
            }
        }
        if (!loaded_saved && LittleFS.exists("/boot_gray.bin")) {
            File gf = LittleFS.open("/boot_gray.bin", "r");
            if (gf) {
                if (gf.size() == GRAY_FRAME_BYTES) {
                    if (gf.read((uint8_t *)grayFrame, GRAY_FRAME_BYTES) == GRAY_FRAME_BYTES) {
                        reconstruct_rgb_from_gray(bright_factor);
                        loaded_saved = true;
                    }
                }
                gf.close();
            }
        }
        if (!loaded_saved && LittleFS.exists("/boot_frame.bin")) {
            uint32_t *tmp_active = (uint32_t *)ps_malloc(ACTIVE_FRAME_BYTES);
            if (tmp_active) {
                File ff = LittleFS.open("/boot_frame.bin", "r");
                if (ff) {
                    if (ff.size() == ACTIVE_FRAME_BYTES &&
                        ff.read((uint8_t *)tmp_active, ACTIVE_FRAME_BYTES) == ACTIVE_FRAME_BYTES) {
                        load_rgb_from_legacy_active_frame(tmp_active, false);
                        loaded_saved = true;
                    }
                    ff.close();
                }
                free(tmp_active);
            }
        }
    } else {
        build_gamma_table(1.0f);
    }

    if (!loaded_saved) {
        load_rgb_from_legacy_active_frame((const uint32_t *)MATRIX128_ARTWORK, true);
    }

    const float init_mode_scale = get_active_mode_scale(s_boost_enabled);
    build_gamma_table(init_mode_scale * ((float)s_display_brightness_pct / 100.0f));
    rebuild_gray_from_raw_rgb();
    pack_control_waveforms();
    pack_dma_stream();
    load_wifi_credentials();

    // Purge DP32020A cleanly and start 16-bit LCD_CAM + GDMA + 13-reg DP3356 init (Base mode)
    delay(200);
    init_1reg_per_frame_clean();

    setup_wifi_server();
    Serial.printf("[SETUP] PureGlow 1:1 OE/DCK (mode=%u P=%lu dwell=%lu REG11=0x%04X scale=%.2f SelfTest=%d/1000) Studio Started! FreeDRAM=%lu B | FreePSRAM=%lu B\n",
                  (unsigned int)s_scan_mode,
                  (unsigned long)s_glow_total_passes,
                  (unsigned long)s_pure_glow_dwell,
                  s_active_regs[12],
                  init_mode_scale,
                  (int)s_self_test_pulses,
                  (unsigned long)ESP.getFreeHeap(),
                  (unsigned long)ESP.getFreePsram());
}

void loop() {
    static uint32_t last_ms = 0;
    static uint32_t last_frames = 0;
    static uint32_t last_b0 = 0;
    static uint32_t last_b1 = 0;
    static uint32_t last_vsync = 0;

    service_wifi();

    if (__atomic_exchange_n(&s_rebuild_all_dirty, false, __ATOMIC_SEQ_CST)) {
        const uint32_t t0 = millis();
        __atomic_exchange_n(&s_dirty_line_mask, 0, __ATOMIC_SEQ_CST);
        const float mode_scale = get_active_mode_scale(s_boost_enabled);
        build_gamma_table(mode_scale * ((float)s_display_brightness_pct / 100.0f));
        rebuild_gray_from_raw_rgb();
        pack_dma_stream();
        Serial.printf("[REBUILD] %lums bright=%u%% scale=%.2f rgb0=(%u,%u,%u)\n",
                      (unsigned long)(millis() - t0),
                      s_display_brightness_pct,
                      mode_scale,
                      s_raw_rgb888[0], s_raw_rgb888[1], s_raw_rgb888[2]);
    } else {
        uint32_t mask = __atomic_exchange_n(&s_dirty_line_mask, 0, __ATOMIC_SEQ_CST);
        if (mask != 0) {
            for (uint32_t r = 0; r < ROWS; ++r) {
                if (mask & (1UL << r)) pack_dma_line(r);
            }
        }
    }

    if (s_boost_dirty) {
        s_boost_dirty = false;
        apply_boost_hardware(s_target_boost_state);
        ws.textAll("BOOT_BOOST:" + String(s_boost_enabled ? 1 : 0));
    }

    if (s_save_requested) {
        s_save_requested = false;
        save_state_to_littlefs();
    }

    // Serial scan-mode, Pure-Glow P-count, REG11 A/B, and diagnostic pattern hotkeys
    if (Serial.available()) {
        char ch = Serial.read();
        if (ch == '1') {
            switch_scan_mode(SCAN_MODE_101HZ);
        } else if (ch == '2') {
            switch_scan_mode(SCAN_MODE_77HZ);
        } else if (ch == '0') {
            switch_scan_mode(SCAN_MODE_PUREGLOW_100HZ, 2u, 680u);
        } else if (ch >= '3' && ch <= '8') {
            switch_scan_mode(SCAN_MODE_PUREGLOW_100HZ, (uint32_t)(ch - '0'), 0);
        } else if (ch == '9') {
            uint32_t next_d = (s_pure_glow_dwell == 680u) ? 900u : ((s_pure_glow_dwell == 900u) ? 520u : 680u);
            switch_scan_mode(SCAN_MODE_PUREGLOW_100HZ, s_glow_total_passes, next_d);
        } else if (ch == 'r' || ch == 'R') {
            s_active_regs[12] = 0x1180;
            init_1reg_per_frame_clean();
            Serial.printf("[REG11] 0x%04X (High-Efficiency Boost ON) re-init complete\n", s_active_regs[12]);
        } else if (ch == 'n' || ch == 'N') {
            s_active_regs[12] = 0x1100;
            init_1reg_per_frame_clean();
            Serial.printf("[REG11] 0x%04X (High-Efficiency OFF) re-init complete\n", s_active_regs[12]);
        } else if (ch == 'w' || ch == 'W') {
            memset(s_raw_rgb888, 255, RAW_RGB_BYTES);
            s_rebuild_all_dirty = true;
            Serial.println("[CAL] Solid White active");
        } else if (ch == 'a' || ch == 'A') {
            load_rgb_from_legacy_active_frame((const uint32_t *)MATRIX128_ARTWORK, true);
            s_rebuild_all_dirty = true;
            Serial.println("[CAL] Default artwork restored");
        } else if (ch == '[') {
            s_base_scale = (s_base_scale > 0.15f) ? (s_base_scale - 0.05f) : 0.10f;
            apply_boost_hardware(false);
        } else if (ch == ']') {
            s_base_scale = (s_base_scale + 0.05f <= MAX_SAFE_SCALE) ? (s_base_scale + 0.05f) : MAX_SAFE_SCALE;
            apply_boost_hardware(false);
        } else if (ch == 'b' || ch == 'B') {
            apply_boost_hardware(!s_boost_enabled);
            ws.textAll("BOOT_BOOST:" + String(s_boost_enabled ? 1 : 0));
        } else if (ch == 't' || ch == 'T') {
            for (uint32_t y = 0; y < MATRIX_HEIGHT; ++y) {
                for (uint32_t x = 0; x < MATRIX_WIDTH; ++x) {
                    size_t idx = (y * MATRIX_WIDTH + x) * 3;
                    uint8_t r = 0, g = 0, b = 0;
                    if (y < 32) { r = (x * 2); }
                    else if (y < 64) { g = (x * 2); }
                    else if (y < 96) { b = (x * 2); }
                    else { uint8_t v = (x * 2); r = g = b = v; }
                    s_raw_rgb888[idx] = r; s_raw_rgb888[idx+1] = g; s_raw_rgb888[idx+2] = b;
                }
            }
            s_rebuild_all_dirty = true;
            Serial.println("[DIAG] Gradient bars active (R/G/B/W)");
        } else if (ch == 'u' || ch == 'U') {
            memset(s_raw_rgb888, 0, RAW_RGB_BYTES);
            for (uint32_t y = 20; y < 30; ++y) {
                for (uint32_t x = 0; x < MATRIX_WIDTH; ++x) {
                    size_t idx = (y * MATRIX_WIDTH + x) * 3;
                    s_raw_rgb888[idx] = s_raw_rgb888[idx+1] = s_raw_rgb888[idx+2] = 255;
                }
            }
            s_rebuild_all_dirty = true;
            Serial.println("[DIAG] White bar y=20..29 active");
        } else if (ch == 'c' || ch == 'C') {
            memset(s_raw_rgb888, 0, RAW_RGB_BYTES);
            for (uint32_t y = 0; y < MATRIX_HEIGHT; ++y) {
                for (uint32_t x = 0; x < MATRIX_WIDTH; ++x) {
                    size_t idx = (y * MATRIX_WIDTH + x) * 3;
                    uint8_t r = 0, g = 0, b = 0;
                    if (x == 0 || x == 127 || y == 0 || y == 127) { r = 255; g = 255; b = 255; }
                    else if (x == y) { r = 255; g = 180; b = 0; }
                    else if (y == 31 || y == 63 || y == 95) { g = 255; }
                    else if (y == 32 || y == 64 || y == 96) { b = 255; }
                    else if (y >= 12 && y <= 20) { r = 140; g = 140; b = 140; }
                    s_raw_rgb888[idx] = r; s_raw_rgb888[idx+1] = g; s_raw_rgb888[idx+2] = b;
                }
            }
            s_rebuild_all_dirty = true;
            Serial.println("[DIAG] 1px geometry + mid-gray stripe check active");
        } else if (ch == 'g' || ch == 'G') {
            static const float lvls[4] = { 0.10f, 0.30f, 0.65f, 1.00f };
            for (uint32_t y = 0; y < MATRIX_HEIGHT; ++y) {
                uint32_t gy = y / 32;
                for (uint32_t x = 0; x < MATRIX_WIDTH; ++x) {
                    float m = lvls[x / 32];
                    size_t idx = (y * MATRIX_WIDTH + x) * 3;
                    uint8_t r = 0, g = 0, b = 0;
                    if (gy == 0) r = (uint8_t)(255.0f * m + 0.5f);
                    else if (gy == 1) g = (uint8_t)(255.0f * m + 0.5f);
                    else if (gy == 2) b = (uint8_t)(255.0f * m + 0.5f);
                    else { r = (uint8_t)(255.0f * m + 0.5f); g = (uint8_t)(100.0f * m + 0.5f); }
                    s_raw_rgb888[idx] = r; s_raw_rgb888[idx+1] = g; s_raw_rgb888[idx+2] = b;
                }
            }
            s_rebuild_all_dirty = true;
            Serial.println("[DIAG] 4x4 Brightness Grid active");
        } else if (ch == 'x' || ch == 'X') {
            enable_ap();
            s_ap_grace_until_ms = millis() + WIFI_AP_HOLD_MS;
            Serial.printf("[WIFI] AP enabled for %lu s\n", (unsigned long)(WIFI_AP_HOLD_MS / 1000));
        } else if (ch == '?' || ch == 'h' || ch == 'H') {
            Serial.println("[HELP] 1:101Hz(P1) 2:77Hz(P1) 0:PureGlow(P2) 3..8:PureGlow(P=3..8) 9:dwell(680/900/520) | r/n:REG11 | [,]:scale b:boost | w:white c:geom a:art | x:AP 120s");
        }
    }

    ws.cleanupClients();

    const uint32_t now = millis();
    if (now - last_ms < 1000) return;

    const int64_t pcnt_t0 = esp_timer_get_time();
    pcnt_counter_clear(PCNT_UNIT_0);
    esp_rom_delay_us(1000);
    int16_t clk_count = 0;
    pcnt_get_counter_value(PCNT_UNIT_0, &clk_count);
    const int64_t pcnt_dt = esp_timer_get_time() - pcnt_t0;
    const float measured_mhz = (pcnt_dt > 0) ? ((float)clk_count / (float)pcnt_dt) : 0.0f;

    const uint32_t frames = s_frame_counter;
    const uint32_t b0 = s_isr_bank0_cnt;
    const uint32_t b1 = s_isr_bank1_cnt;
    const uint32_t vsync = s_vsync_armed_cnt;
    const float fps = (float)(frames - last_frames) * 1000.0f / (float)(now - last_ms);
    const uint32_t db0 = b0 - last_b0;
    const uint32_t db1 = b1 - last_b1;
    const uint32_t dvsync = vsync - last_vsync;
    last_ms = now;
    last_frames = frames;
    last_b0 = b0;
    last_b1 = b1;
    last_vsync = vsync;

    Serial.printf("[TELEMETRY] FPS: %.2f | CLK: %.2f MHz | M%u P=%lu dw=%lu REG11=0x%04X | Mode: %s(%.2f) | Bright: %u%% | FreeDRAM: %lu B | fill=%luus b0=%lu b1=%lu vsync=%lu\n",
                  fps, measured_mhz,
                  (unsigned int)s_scan_mode,
                  (unsigned long)((s_scan_mode == SCAN_MODE_PUREGLOW_100HZ) ? s_glow_total_passes : 1u),
                  (unsigned long)s_pure_glow_dwell,
                  s_active_regs[12],
                  s_boost_enabled ? "BOOST" : "BASE",
                  get_active_mode_scale(s_boost_enabled),
                  s_display_brightness_pct,
                  (unsigned long)ESP.getFreeHeap(),
                  (unsigned long)s_fill_us,
                  (unsigned long)db0,
                  (unsigned long)db1,
                  (unsigned long)dvsync);
}
