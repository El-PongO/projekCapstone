# Integra Agency — Gaya Tutor M7

Proyek ini menyesuaikan **gaya coding** dari `tutorM7nmp.zip`, dengan tampilan Jetpack Compose Integra Agency **tetap dipertahankan**.

## Perbedaan dari tutor

- Tutor: Kotlin XML + Fragment + ViewBinding; project ini: **Jetpack Compose** sesuai permintaan Capstone sebelumnya.
- Komunikasi API sama seperti tutor: `App.kt` (singleton Retrofit + Moshi), `WebService.kt` (endpoint), `Models.kt` (data class), `ApiService.kt` (pemanggilan API singkat).
- Backend mengikuti tutor: `index.js`, `config/database.js`, `models`, `controllers`, `routes`, `seeders` dengan Sequelize + MySQL.
- Endpoint dan bentuk JSON disesuaikan dengan aplikasi yang sudah ada, jadi dashboard tidak perlu dirombak.

## Menjalankan Backend Node.js

1. Buka folder `server`, lalu jalankan `npm i`.
2. Siapkan MySQL dan import `server\integradb.sql` hanya ke **database kosong khusus demo**. SQL berisi `DROP TABLE`; jangan import ulang ke database yang sudah berisi data.
3. Copy `.env.example` ke `.env`. Isi `DB_NAME`, `DB_USER`, `DB_PASS` (atau `DB_PASSWORD`), `JWT_SECRET` acak panjang (minimal 32 karakter). Gunakan database demo, bukan database produksi.
4. Hanya untuk database demo, `npm run seed` dapat membuat akun `ADM-001`, `UPL-001`, `DNL-001` dan data demo lain yang belum ada. Password akun yang sudah ada tidak diubah; password akun baru memakai `SEED_DEMO_PASSWORD` atau default `password123`.
5. Jalankan `npm run dev`, dan periksa `http://localhost:3001/api/health` dan `http://localhost:3001/api/health/db`.

Catatan: alih-alih `sequelize.sync({ force:true })` seperti tutor, server menggunakan database yang diimpor melalui SQL karena banyak tabel terkait dan tidak boleh terhapus saat server start.

## Android Emulator

1. Buka root project di Android Studio, lakukan Gradle Sync.
2. Untuk Emulator standar, tambahkan ke `local.properties`:

   ```properties
   apiBaseUrl=http://10.0.2.2:3001/
   ```

3. Jika koneksi 10.0.2.2 gagal, jalankan di PowerShell Windows:

   ```powershell
   & "C:\Android\Sdk\platform-tools\adb.exe" devices
   & "C:\Android\Sdk\platform-tools\adb.exe" reverse tcp:3001 tcp:3001
   ```

   Lalu ubah `local.properties`:

   ```properties
   apiBaseUrl=http://127.0.0.1:3001/
   ```

   Uji `http://127.0.0.1:3001/api/health` dari Chrome Emulator, lalu **Sync + Rebuild + Run** project Android.

4. Login dengan akun demo yang dibuat seed; password mengikuti `SEED_DEMO_PASSWORD` saat akun dibuat (default `password123`).

## Pembayaran invoice admin

Di **Master Payments**, admin dapat melihat total, jumlah dibayar, dan sisa
invoice. Pilih **record payment** untuk mencatat nominal yang sudah diterima
(lebih dari nol, maksimal sisa, hingga dua angka desimal), atau pilih **Mark
remaining as paid** untuk mencatat seluruh sisa. Jika saldo berubah atau gagal
dimuat, muat ulang sebelum mencoba kembali. Navigasi **Previous / Next**
menampilkan invoice per halaman; tab dan jumlah hanya berlaku pada halaman
tersebut. Urutan mengikuti tanggal invoice terbaru, lalu ID terbaru. Invoice
baru dapat menggeser isi halaman, jadi muat ulang saat data berubah. Batas
offset API adalah 100.000; aplikasi memperingatkan jika batas tercapai dan
masih mungkin ada invoice lebih lama.

## Android fisik dan Firebase

- Untuk perangkat USB yang terhubung, periksa `adb devices -l`, lalu jalankan
  `adb reverse tcp:3001 tcp:3001`. Dengan `apiBaseUrl=http://127.0.0.1:3001/`,
  bangun ulang APK dan buka `http://127.0.0.1:3001/api/health` dari browser
  perangkat. Pengaturan reverse harus dibuat ulang setelah koneksi ADB terputus.
- Alternatifnya, gunakan alamat LAN komputer yang **saat ini** aktif sebagai
  `apiBaseUrl`, misalnya `http://<alamat-komputer>:3001/`. Perangkat dan komputer
  harus dapat saling menjangkau, dan firewall harus mengizinkan port backend.
  Uji endpoint health dari perangkat dan bangun ulang APK setelah URL berubah.
- Push FCM memerlukan konfigurasi Android `app\google-services.json` yang cocok
  dengan proyek Firebase dan application ID, serta `FIREBASE_SERVICE_ACCOUNT`
  dalam `server\.env` yang menunjuk ke file service-account JSON proyek yang
  sama. Simpan private key di luar repositori dan jangan commit credentials.
  Restart backend, izinkan notifikasi pada perangkat, login, lalu verifikasi
  pengiriman FCM ke perangkat. Notifikasi internal tetap tersedia tanpa FCM.

## Struktur utama

```text
app/src/main/java/com/example/projectcapstone/
  App.kt              # Retrofit singleton dan Moshi
  WebService.kt       # interface GET / POST
  Models.kt           # data class
  ApiService.kt       # login, dashboard, performance
  MainActivity.kt     # tampilan Jetpack Compose asli

server/
  index.js
  src/config/database.js
  src/models/User.js
  src/models/Project.js
  src/models/AgentHierarchy.js
  src/controllers/authController.js
  src/controllers/dashboardController.js
  src/controllers/performanceController.js
  src/routes/authRoute.js
  src/routes/dashboardRoute.js
  src/routes/performanceRoute.js
  src/middleware/authMiddleware.js
  src/seeders/seed.js
```

## Status pengujian

Jalankan `npm test` di `server` dan `.\gradlew.bat :app:assembleDebug` di root
untuk memeriksa backend dan membangun APK debug. Pengujian perangkat dan FCM
memerlukan perangkat, backend, dan konfigurasi yang sesuai.
