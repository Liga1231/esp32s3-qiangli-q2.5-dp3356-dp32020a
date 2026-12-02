# Matrix Studio — Android Companion App (v1.7.6)

[![Version](https://img.shields.io/badge/Version-v1.7.6%20(versionCode%2014)-3DDC84.svg)]()
[![Android](https://img.shields.io/badge/Android-14--17%20(minSdk%2034%20%7C%20targetSdk%2037)-blue.svg)]()
[![Package](https://img.shields.io/badge/Package-inc.liga.matrixstudio-orange.svg)]()

> **Русский & English**  
> Нативное Android-приложение для управления LED-матрицей `128×128` на базе ESP32-S3 по Wi-Fi (точка доступа или домашняя сеть).  
> Native Android companion app for controlling the ESP32-S3 `128×128` LED matrix over Wi-Fi (Access Point or home LAN).

---

## 🌐 Выбор языка / Language Navigation
* [🇷🇺 **Русская версия**](#-русская-версия)
* [🇬🇧 **English Version**](#-english-version)

---

# 🇷🇺 Русская версия

## ✨ Возможности приложения (v1.7.6)

1. **Управление списком матриц (`MainActivity` / `DeviceStore`):**
   * Хранение нескольких матриц локально на телефоне (по умолчанию добавляется `192.168.4.1`).
   * Проверка доступности в реальном времени (`ConnectionProbe`), отчёт диагностики с копированием в буфер и поддержка разрешения `ACCESS_LOCAL_NETWORK` для Android 16–17 (`API 36–37`).
2. **Локальная библиотека изображений (`LibraryStore` / `MatrixFrameEncoder` / `MatrixWebSocketClient`):**
   * Импорт PNG, JPG, WebP, GIF, BMP и HEIC/HEIF (до 20 МБ) прямо с телефона.
   * Автоматический учёт EXIF-ориентации, аккуратное вписывание на холст $128 \times 128$ с фильтрацией резкости (+30%) и насыщенности (+20%), совпадающей со штатной Web Studio (точные файлы $128 \times 128$ передаются без изменений).
   * Отправка кадра на экран по WebSocket (`0x05`, 49 155 байт) в одно касание с очередью отправки до 12 изображений.
3. **Настройка домашнего Wi-Fi матрицы (`WifiConfigClient`):**
   * Опрос `GET /status` и настройка STA-сети через `POST /wifi` (только 2.4 ГГц).
   * Автоматическое предложение добавить полученный LAN IP-адрес матрицы в список устройств.
4. **Полноэкранная Web Studio (`ControlActivity`):**
   * Открывает встроенный веб-интерфейс ESP32-S3 на весь экран и перехватывает отправленные кадры для сохранения в библиотеку телефона.
5. **Встроенная инструкция в 4 шага и FAQ:**
   * Работает полностью оффлайн внутри приложения.

## 📲 Установка APK

Готовый файл **`MatrixStudio-1.7.6-debug.apk`** находится в разделе **GitHub Releases** этого репозитория.
1. Скачайте `MatrixStudio-1.7.6-debug.apk` на смартфон (Android 14 / 15 / 16 / 17).
2. Разрешите установку из неизвестных источников и установите APK.
3. Подключитесь к Wi-Fi матрицы (`matrix 128x128`, пароль `123456788`) или к вашей домашней сети, если матрица уже привязана к роутеру.

## 🛠️ Сборка из исходников (Gradle)

Требуется **JDK 17** и **Android SDK Platform 37** (`compileSdk = 37`, `minSdk = 34`, `targetSdk = 37`).

```powershell
# Укажите путь к Android SDK в android/local.properties:
# sdk.dir=C:\\Users\\<User>\\AppData\\Local\\Android\\Sdk

.\gradlew.bat assembleDebug
# Собранный APK: app/build/outputs/apk/debug/app-debug.apk
```

---

# 🇬🇧 English Version

## ✨ App Features (v1.7.6)

1. **Multi-Device Local Management (`MainActivity` / `DeviceStore`):**
   * Stores multiple matrix endpoints locally on the phone (defaults to `192.168.4.1`).
   * Live reachability probe (`ConnectionProbe`), copyable diagnostic report, and `ACCESS_LOCAL_NETWORK` permission support for Android 16–17 (`API 36–37`).
2. **On-Device Image Library (`LibraryStore` / `MatrixFrameEncoder` / `MatrixWebSocketClient`):**
   * Imports PNG, JPG, WebP, GIF, BMP, and HEIC/HEIF images (up to 20 MB).
   * Automatic EXIF orientation, 128×128 aspect-preserving fit with Web Studio-matched sharpness (+30%) and saturation (+20%) enhancement (exact 128×128 images are passed through untouched).
   * 1-tap RGB888 WebSocket (`0x05`, 49,155 bytes) upload with a 12-item send queue.
3. **Home Wi-Fi Provisioning (`WifiConfigClient`):**
   * Polls `GET /status` and provisions 2.4 GHz router credentials via `POST /wifi`.
   * Offers 1-tap addition of the newly assigned LAN IP to your saved matrix list.
4. **Fullscreen Embedded Web Studio (`ControlActivity`):**
   * Displays the ESP32-S3 Web UI fullscreen and hooks explicit frame sends so creations can be saved to the phone library.
5. **Built-In 4-Step Guide & FAQ:**
   * Works completely offline without cloud accounts or internet access.

## 📲 Installing the APK

Download **`MatrixStudio-1.7.6-debug.apk`** from this repository's **GitHub Releases** page.
1. Transfer/download `MatrixStudio-1.7.6-debug.apk` onto an Android 14–17 device (`API 34–37`).
2. Allow installing unknown apps if prompted and install the APK.
3. Connect to the matrix Wi-Fi (`matrix 128x128`, password `123456788`) or your home Wi-Fi if already provisioned.

## 🛠️ Building from Source (Gradle)

Requires **JDK 17** and **Android SDK Platform 37** (`compileSdk = 37`, `minSdk = 34`, `targetSdk = 37`).

```powershell
# Set your Android SDK path in android/local.properties:
# sdk.dir=C:\\Users\\<User>\\AppData\\Local\\Android\\Sdk

.\gradlew.bat assembleDebug
# Output APK: app/build/outputs/apk/debug/app-debug.apk
```
