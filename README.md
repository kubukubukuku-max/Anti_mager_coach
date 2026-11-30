# 🏃‍♂️ Anti-Mager Coach

![Platform](https://img.shields.io/badge/Platform-Android-3DDC84?style=flat&logo=android&logoColor=white)
![Language](https://img.shields.io/badge/Language-Kotlin-7F52FF?style=flat&logo=kotlin&logoColor=white)
![AI](https://img.shields.io/badge/AI-Groq%20%7C%20Gemini-F55036?style=flat)
![Storage](https://img.shields.io/badge/Storage-Offline--First-2E7D32?style=flat)

**Anti-Mager Coach** adalah aplikasi Android pribadi (*offline-first*) yang berfungsi sebagai pelatih kebugaran harian (*AI Personal Coach*). Dirancang agar ringan, cepat dibuka tanpa hambatan layar login, dan tetap andal meskipun tanpa koneksi internet.

---

## ✨ Fitur Utama

* **🤖 AI Personal Coach (Groq API & Fallback):**
  * Menggunakan **Groq API** (`https://api.groq.com/openai/v1/chat/completions`) untuk respons cepat dengan model utama `openai/gpt-oss-20b` dan cadangan `openai/gpt-oss-120b`.
  * Nama model AI dapat diubah langsung dari menu **Pengaturan** di HP tanpa perlu *build* ulang APK.
  * Mendukung fallback ke **Gemini API** serta `CoachingEngine` lokal apabila perangkat sedang *offline* atau API tidak merespons.
  * Dilengkapi **diagnostik error langsung di UI** (menampilkan kode HTTP, model yang dipakai, dan pesan server) untuk mempermudah pelacakan kendala.
* **❤️ Integrasi Google Health Connect:**
  * Membaca riwayat sesi olahraga dari Health Connect sebagai bahan evaluasi dan rekomendasi latihan oleh AI Coach.
* **💾 100% Lokal Tanpa Login + Backup JSON:**
  * Seluruh riwayat latihan, *streak*, dan preferensi tersimpan lokal di perangkat (Room Database & SharedPreferences) tanpa ketergantungan server akun.
  * Fitur **Export & Import Backup (`.json`)** berbasis Android Storage Access Framework—file cadangan bisa langsung disimpan ke memori perangkat atau Google Drive (API Key tidak ikut diekspor demi keamanan).
* **🔄 In-App Update via GitHub Releases:**
  * Menu **Pengaturan → Cek Update** otomatis memeriksa versi terbaru di halaman GitHub Releases dan mengunduh file APK pembaruan untuk dipasang menimpa versi lama tanpa menghapus data.

---

## 🛠️ Teknologi & Arsitektur

| Komponen | Teknologi |
| :--- | :--- |
| **Bahasa & UI** | Kotlin, Android Native |
| **Penyimpanan Lokal** | Room Database, SharedPreferences |
| **Layanan AI** | Groq API (`openai/gpt-oss-20b`, `openai/gpt-oss-120b`), Gemini API |
| **Data Kesehatan** | Google Health Connect |
| **Backup Data** | JSON (Storage Access Framework) |
| **CI/CD & Rilis** | GitHub Actions (Auto-build `app-debug.apk` & GitHub Releases) |

---

## 📲 Cara Instalasi & Konfigurasi

1. **Unduh APK:** Buka halaman [Releases](https://github.com/kubukubukuku-max/Anti_mager_coach/releases) dan unduh file `app-debug.apk` dari versi terbaru.
2. **Pasang di Perangkat:** Instal file APK di HP atau tablet Android (aktifkan izin *Install unknown apps* jika diminta).
3. **Atur API Key AI:**
   * Buat API Key gratis di [Groq Console](https://console.groq.com/keys).
   * Buka aplikasi **Anti-Mager Coach → Pengaturan**.
   * Pilih penyedia **Groq**, masukkan API Key (`gsk_...`), pastikan model diatur ke `openai/gpt-oss-20b` (atau `openai/gpt-oss-120b`), lalu ketuk **Simpan Key**.
4. **Hubungkan Health Connect:** Berikan izin baca data olahraga di menu aplikasi atau melalui **Setelan Android → Health Connect → Izin aplikasi → Anti-Mager Coach**.

---

## 🚀 Alur Build & Rilis Otomatis (CI/CD)

Repository ini menggunakan **GitHub Actions** untuk merakit APK secara otomatis setiap kali ada pembaruan versi:

1. Lakukan perubahan kode dan pastikan lolos kompilasi (`./gradlew assembleDebug`).
2. Naikkan `versionCode` (+1) dan `versionName` di `app/build.gradle.kts`, contohnya:
   ```kotlin
   versionCode = 7
   versionName = "1.1.5"
   ```
3. *Push* perubahan ke branch utama di GitHub.
4. GitHub Actions akan mendeteksi `versionName` baru, merakit `app-debug.apk`, dan otomatis menerbitkan GitHub Release baru agar langsung terdeteksi oleh tombol **Cek Update** di aplikasi.

> **Catatan:** Jika `versionName` tidak diubah saat *push*, kode tetap tersimpan di repository tanpa membuat rilis APK baru.

---

## 🗺️ Rencana Pengembangan

- [ ] Sinkronisasi otomatis Google Health Connect (*on-resume* & latar belakang via `WorkManager`)
- [ ] Agregasi seluruh riwayat olahraga sepanjang masa untuk analisis AI Personal Coach jangka panjang (`v1.2.0`)
- [ ] Opsi sinkronisasi *cloud* ringan via Google Sheets + Apps Script (HP ↔ Tablet)
