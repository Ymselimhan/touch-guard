[🇬🇧 English](README.md) | [🇹🇷 Türkçe](README.tr.md)

# TouchGuard

![Sürüm](https://img.shields.io/badge/s%C3%BCr%C3%BCm-v1.4.1-amber)
![Android](https://img.shields.io/badge/Android-11%2B%20(API%2030%2B)-green)
![Wear OS](https://img.shields.io/badge/Wear%20OS-3.0%2B%20(API%2030%2B)-blue)
![Kotlin](https://img.shields.io/badge/Kotlin-2.1.20-purple)

**TouchGuard**, Android telefon veya tabletinizin dokunmatiğini Wear OS akıllı saatiniz üzerinden uzaktan kilitlemenizi ve korumanızı sağlayan bir çift modüllü yardımcı uygulamadır. Video izlerken yanlış dokunmaları engeller, isteğe bağlı siyah ekran perdesiyle ekranı karartır, uygulama değiştirme / kaçış girişimlerine karşı ekranı kilitler ve hem Wear Data Layer hem de doğrudan Bluetooth Low Energy (BLE) üzerinden çalışır.

---

## Öne Çıkan Özellikler

- **Uzaktan Dokunmatik Kilidi (Dondurma Modu):** Aktif uygulamanın üzerine tam ekran saydam bir `TYPE_ACCESSIBILITY_OVERLAY` katmanı yerleştirerek tüm dokunmaları yutar. Video izlerken yanlışlıkla ekrana basmayı önlemek veya cihazı başka birine verirken ekrandan çıkmasını engellemek için idealdir.
- **Siyah Perde (Blackout):** Arka plandaki içerik/uygulama çalışmaya devam ederken ekranı tamamen siyah bir katmanla örter ve ekran parlaklığını en düşük seviyeye (`0.01f`) çeker.
- **Uzaktan Ekran Kilitleme:** Saatten tek dokunuşla cihazın kilit ekranını tetikler (`GLOBAL_ACTION_LOCK_SCREEN`).
- **Kaçış Koruması:** Kilit aktifken `Geri (BACK)`, `Ana Ekran (HOME)` ve `Son Uygulamalar (APP_SWITCH)` tuşlarını engeller; pencere durumu değişikliklerini izler. Başka bir uygulamaya geçiş, Son Uygulamalar (Recents/Overview), Bildirim Paneli veya Hızlı Ayarlar açılmaya çalışılırsa dokunmatik katmanını sıfırlayıp cihaz ekranını otomatik olarak kilitler.
- **Donanım Tuş Kısayolları ve Acil Açma:**
  - **Dondur:** `Ses Artırma + Ses Kısma` tuşlarına aynı anda basın (1. basış).
  - **Siyah Perde:** Dondurulmuş haldeyken `Ses Artırma + Ses Kısma` tuşlarına tekrar aynı anda basın (2. basış).
  - **Acil Açma (Saat Yanınızda Değilse):** `Ses Kısma` tuşuna **2.5 saniye içinde art arda 5 kez** basarak kilidi anında açın.
- **Çift Bağlantı Mimarisi (`TEL` / `TAB`):**
  - **Telefon Modu (`TEL`):** Standart Wear OS eşleşmesi üzerinden **Wearable Data Layer** (`MessageClient`) kullanır; Wi-Fi gerektirmez.
  - **Tablet Modu (`TAB`):** Wear OS eşleşmesi olmayan Android tablet veya ikincil cihazları kontrol etmek için doğrudan **BLE GATT Sunucu/İstemci** (`TouchGuardBleServer` / `WatchBleGuardClient`) bağlantısı kurar.
- **Wear OS Tile (Kart) Desteği:** `TouchGuardTileService` sayesinde saat arayüzündeki kartlar (Tiles) üzerinden uygulamayı açmadan tek dokunuşla **Dondur / Kilidi Aç** ve **Ekranı Kilitle** komutlarını gönderebilirsiniz.
- **Kilit Ekranı Uyumu:** Ekran kapanıp açıldığında kilit modunu korur ve cihazın kilit ekranı (Keyguard) açılana kadar dokunmatik katmanını yeniden eklemez.

---

## Proje Yapısı

```text
touch-guard/
├── mobile/   # Android telefon & tablet uygulaması (AccessibilityService, BLE GATT Sunucusu, Wear Listener, Compose Arayüzü)
├── wear/     # Wear OS saat uygulaması (Wear Compose Arayüzü, TileService, Data Layer & BLE İstemcisi)
└── gradle/   # Sürüm kataloğu (libs.versions.toml) ve Gradle wrapper
```

| Modül | Application ID | Min SDK | Target / Compile SDK | Sürüm |
| :--- | :--- | :--- | :--- | :--- |
| `:mobile` | `com.touchguard.app` | 30 (Android 11) | 36 | `1.4.1` (`versionCode = 7`) |
| `:wear` | `com.touchguard.app` | 30 (Wear OS 3.0) | 36 | `1.4.1` (`versionCode = 7`) |

---

## Gereksinimler

### Cihazlar
- **Telefon / Tablet:** Bluetooth açık Android 11 (API 30) veya üzeri cihaz.
- **Akıllı Saat:** Wear OS 3.0 (API 30) veya üzeri akıllı saat.

### Derleme Ortamı
- **JDK:** 17
- **Android SDK:** Compile SDK 36 (`ANDROID_HOME` veya `local.properties` ile tanımlı)
- **Gradle / Araç Zinciri:** Gradle `9.7.1` (wrapper projede dahildir), Android Gradle Plugin `9.3.0`, Kotlin `2.1.20`

---

## 0'dan Derleme ve Kurulum

### 1. Android SDK Yolunu Tanımlayın
Proje kök dizinindeki `local.properties` dosyasının yerel Android SDK dizininizi gösterdiğinden emin olun (veya `ANDROID_HOME` ortam değişkenini ayarlayın):

```properties
sdk.dir=/path/to/Android/Sdk
```

### 2. Release APK'ları Derleyin
Proje kök dizininde Gradle wrapper'ı çalıştırın:

```bash
./gradlew assembleRelease
```

> **Not:** `build.gradle.kts` içinde `release` yapılandırması yerel yüklemeler için varsayılan olarak debug imzalama (`signingConfigs.getByName("debug")`) kullanır. Dağıtım öncesinde kendi release keystore yapılandırmanızı ekleyin.

Derlenen APK dosyaları şu yollarda oluşturulur:
- **Telefon / Tablet:** `mobile/build/outputs/apk/release/mobile-release.apk`
- **Wear OS Saat:** `wear/build/outputs/apk/release/wear-release.apk`

### 3. ADB ile Kurulum

**Telefon veya Tablet (USB veya Kablosuz ADB):**
```bash
adb install -r mobile/build/outputs/apk/release/mobile-release.apk
```

**Wear OS Saat (Kablosuz Hata Ayıklama):**
1. Saatte **Geliştirici Seçenekleri** → **ADB Hata Ayıklama** → **Kablosuz Hata Ayıklama** ayarlarını açın.
2. Bilgisayarınızdan saate bağlanın:
   ```bash
   adb pair <saat-ip>:<eslestirme-portu>
   adb connect <saat-ip>:<baglanti-portu>
   ```
3. Saat APK'sını yükleyin:
   ```bash
   adb -s <saat-ip>:<baglanti-portu> install -r wear/build/outputs/apk/release/wear-release.apk
   ```

---

## Erişilebilirlik Servisi ve İzinler

### Android Telefon / Tablet Tarafı (`:mobile`)
1. **TouchGuard** uygulamasını açın ve **Erişilebilirlik Ayarlarını Aç** butonuna dokunun.
2. *Yüklü uygulamalar / İndirilen servisler* bölümünden **TouchGuard** servisini etkinleştirin.
   - **Android 13+ Kısıtlı Ayarlar Uyarısı:** Dışarıdan APK ile yüklemede anahtar pasif görünürse **Ayarlar → Uygulamalar → TouchGuard → Sağ üst ⋮ → Kısıtlı ayarlara izin ver** yolunu izleyip tekrar Erişilebilirlik menüsüne dönün.
3. **Pil Optimizasyonunu Kaldırın:** Arka plan kısıtlayıcılarının servisi uyutmaması için uygulama içinden **Pil Kısıtlamasını Kaldır** (`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`) iznini verin.
4. **Bluetooth İzinleri (Android 12+):** Tablet modu (`TAB`) için cihazın BLE GATT sunucusu olarak yayın yapabilmesi adına istenen `BLUETOOTH_ADVERTISE` ve `BLUETOOTH_CONNECT` izinlerini onaylayın.

### Wear OS Saat Tarafı (`:wear`)
- **Telefon Modu (`TEL`):** Eşleştirilmiş saat-telefon bağlantısı üzerinden Wear OS Data Layer (`play-services-wearable`) ile ek izin gerektirmeden çalışır.
- **Tablet Modu (`TAB`):** Saat üzerinden `TAB` sekmesine geçerken istenen Yakındaki Cihazlar (`BLUETOOTH_SCAN`, `BLUETOOTH_CONNECT`) — Android 11 / API 30 cihazlarda ayrıca `ACCESS_FINE_LOCATION` — izinlerini verin.
- **Wear OS Tile (Kart):** Saatin kartlar ekranına **TouchGuard** kartını ekleyerek uygulamayı açmadan Dondur/Kilidi Aç ve Ekranı Kilitle işlemlerini kullanabilirsiniz.

---

## Bildirilen İzinlerin Özeti

- **`:mobile`:** `VIBRATE`, `INTERNET`, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, `BLUETOOTH_ADVERTISE`, `BLUETOOTH_CONNECT` (API ≤ 30 için `BLUETOOTH`, `BLUETOOTH_ADMIN`), `BIND_ACCESSIBILITY_SERVICE`.
- **`:wear`:** `VIBRATE`, `RECEIVE_BOOT_COMPLETED`, `BLUETOOTH_SCAN` (`neverForLocation`), `BLUETOOTH_CONNECT` (API ≤ 30 için `BLUETOOTH`, `BLUETOOTH_ADMIN`, `ACCESS_FINE_LOCATION`).

---

## Sürüm

- **Güncel Sürüm:** `v1.4.1` (`versionCode = 7`)
