# Extendroid Desktop

Desktop virtual untuk Android yang memakai **launcher secondary display bawaan HP kamu**.

Extendroid Desktop membuat virtual display yang *trusted* dan punya *system decorations*
lewat Shizuku. Android memperlakukannya seperti monitor eksternal sungguhan, jadi sistem
sendiri yang menjalankan launcher `SECONDARY_HOME` (Pixel Launcher, Launcher3, launcher
OEM, atau launcher lain yang mendukung secondary display) dan, di Android baru, taskbar
desktop-nya. Layar HP jadi "monitor" desktop itu: sentuhan, mouse, dan keyboard
diteruskan ke dalamnya.

## Kebutuhan
- Android 11 atau lebih baru
- [Shizuku](https://shizuku.rikka.app/) yang dijalankan lewat **Wireless debugging / ADB**
  (mode root bisa ditolak sistem saat membuat display)
- Launcher dengan dukungan secondary display (hampir semua launcher bawaan sudah ada)

## Cara pakai
1. Unduh APK dari [release `nightly`](../../releases/tag/nightly) atau artifact GitHub Actions.
2. Buka app, beri izin Shizuku.
3. Atur resolusi, DPI, dan launcher (default: launcher bawaan HP).
4. Tekan **Mulai Desktop**.
5. Di desktop, ketuk garis kecil di atas untuk kontrol: Kembali, Home, buka ulang launcher,
   sembunyikan, dan Keluar.

Saat mode desktop aktif, app mengubah sementara pengaturan
`force_desktop_mode_on_external_displays`, `enable_freeform_support`, dan
`force_resizable_activities`, lalu memulihkannya saat keluar (bisa dimatikan).
Tombol **Pulihkan pengaturan sistem** mengembalikannya kapan saja.

## Build
Setiap push ke `master` dibuild otomatis oleh GitHub Actions (`.github/workflows/build.yml`)
dan APK-nya diunggah sebagai artifact serta release `nightly`.

Lokal: `./gradlew assembleDebug`

## Kredit
- Pendekatan virtual display + desktop mode terinspirasi dari
  [NarYuki/Dextop](https://github.com/NarYuki/Dextop) (GPL-3.0).
- Berbasis [Extendroid](https://github.com/legendsayantan/Extendroid) oleh legendsayantan (GPL-3.0).
  Kode Extendroid lama disimpan di branch `legacy-extendroid`.

## Lisensi
GNU General Public License v3.0, lihat `LICENSE.txt`.
