# Extendroid Desktop

Desktop virtual langsung di HP Android, memakai **launcher secondary display bawaan Android** (mis. Launcher3 `SecondaryDisplayLauncher` atau launcher desktop bawaan OEM).
Terinspirasi dari [NarYuki/Dextop](https://github.com/NarYuki/Dextop).

## Cara kerja

1. Lewat **Shizuku** (uid shell), app membuat *virtual display* dengan flag `TRUSTED` + `SHOULD_SHOW_SYSTEM_DECORATIONS`.
2. Karena display itu trusted dan punya dekorasi sistem, Android otomatis menjalankan activity `SECONDARY_HOME` (launcher secondary display bawaan) di sana. App juga memanggilnya ulang sebagai cadangan.
3. Isi display digambar ke `SurfaceView` layar penuh (landscape). Sentuhan, mouse, dan keyboard di-inject ke display tersebut.

## Metode Dextop (default, Android 11+)

1. App meminta overlay display lewat `settings put global overlay_display_devices "WxH/dpi,should_show_system_decorations"`.
2. Overlay display di-mirror ke `SurfaceView` dengan `IWindowManager.mirrorDisplay` (lewat Shizuku).
3. `SurfaceView` itu ada di window overlay aksesibilitas layar penuh, yang menutupi window "Overlay #1" bawaan sistem. Layanan aksesibilitas diaktifkan otomatis lewat Shizuku.

Mode virtual display langsung masih tersedia sebagai cadangan (matikan sakelar Metode Dextop).

## Fitur

- Resolusi: sesuai layar, 1080p, 900p, 720p, atau kustom + pengaturan dpi
- Pilih launcher secondary display (otomatis atau yang terdeteksi di HP)
- Tombol untuk mengaktifkan freeform & `force_desktop_mode_on_external_displays`
- Toolbar desktop: Back, Home, buka aplikasi di desktop, keyboard, tutup desktop
- Sentuhan langsung, mouse fisik, dan keyboard fisik/soft keyboard
- Display tetap hidup saat app ditinggal, aplikasi di desktop terus berjalan

## Kebutuhan

- Android 10+ (dekorasi sistem & launcher otomatis paling andal di Android 13+)
- [Shizuku](https://shizuku.rikka.app/) berjalan dan mengizinkan Extendroid Desktop

## Build

GitHub Actions membangun APK debug di setiap push (`.github/workflows/build.yml`). Ambil dari tab **Actions → artifact `ExtendroidDesktop-debug-apk`**.

Lokal: `./gradlew :app:assembleDebug`

## Lisensi

GPL-3.0 (lihat `LICENSE.txt`). Berbasis dari Extendroid oleh legendsayantan.
