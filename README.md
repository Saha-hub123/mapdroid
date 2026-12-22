# Mapdroid

Aplikasi peta Android berbasis MapLibre Native dengan basemap vektor PMTiles Kecamatan Sukasari.

[![Build and Release](https://github.com/Saha-hub123/mapdroid/actions/workflows/release.yml/badge.svg)](https://github.com/Saha-hub123/mapdroid/actions/workflows/release.yml)
[![Rilis terbaru](https://img.shields.io/github/v/release/Saha-hub123/mapdroid?color=2563EB&label=Rilis)](https://github.com/Saha-hub123/mapdroid/releases/latest)
[![Unduh APK](https://img.shields.io/badge/Unduh-APK-emerald)](https://github.com/Saha-hub123/mapdroid/releases/latest/download/mapdroid.apk)

## Fitur

- Peta vektor dengan MapLibre Native Android SDK.
- Basemap Protomaps dari file PMTiles di Supabase Storage, dengan layer jalan, bangunan, air, tempat, dan POI.
- Pilihan style Supabase PMTiles, MapLibre Demo, OpenFreeMap Bright, Liberty, dan Positron.
- Penanda titik, koordinat, kontrol zoom, serta pelacakan lokasi perangkat.
- Cache PMTiles lokal dan server tile HTTP loopback untuk menyediakan tile ke MapLibre Native.

## Unduh dan instal

Unduh APK terbaru dari [GitHub Releases](https://github.com/Saha-hub123/mapdroid/releases/latest) atau melalui [halaman Mapdroid](https://saha-hub123.github.io/mapdroid/). Buka file APK di Android dan izinkan pemasangan dari sumber tersebut bila diminta.

## Build lokal

Persyaratan: Android SDK dengan platform API 34 dan Java 17. Atur `ANDROID_HOME` ke lokasi Android SDK, lalu jalankan:

```powershell
.\gradlew.bat assembleDebug
```

APK debug berada di `app/build/outputs/apk/debug/app-debug.apk`.

## Rilis otomatis

Workflow [release.yml](.github/workflows/release.yml) berjalan pada setiap push ke `main` atau saat dijalankan manual. Workflow membangun APK release, menamai artefak `mapdroid.apk` dan `mapdroid-<tag>.apk`, lalu membuat GitHub Release.

## Peta PMTiles

Aplikasi mengunduh `kec-sukasari.pmtiles` dari Supabase saat pertama kali memakai layer tersebut, menyimpannya di cache, lalu menyajikan tile MVT melalui server lokal. Cache memiliki nama versi supaya pemasangan aplikasi yang diperbarui mengunduh ulang archive. Metadata archive menyediakan zoom 0–15 dan layer vektor yang digunakan style.

Source-layer, rentang zoom, dan font glyph pada style disesuaikan dengan metadata basemap Protomaps. Error pembacaan tile dicatat pada Logcat dengan tag `PmTilesHttpServer`.

Sumber archive: [Supabase Storage](https://odppzfwkmfbfprlroozf.supabase.co/storage/v1/object/public/pmtiles/kec-sukasari.pmtiles)

Data peta berasal dari OpenStreetMap dan Natural Earth. Atribusi ditampilkan melalui metadata archive.

## Teknologi

- Kotlin, Java 17, Android API 24+
- MapLibre Native Android SDK 11.5.1
- Gradle 8.5
- GitHub Actions untuk build dan rilis APK
- GitHub Pages untuk landing page

## Lisensi

Proyek ini menggunakan [MIT License](LICENSE).
