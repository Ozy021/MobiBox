# MobiBox — klien MikroTik bergaya Winbox untuk HP Android

Aplikasi tidak resmi (bukan produk MikroTik) dengan tampilan seperti Winbox di PC:
menu kiri, jendela bertab, toolbar **+ − ✔ ✘ comment**, tabel dengan flag (X, D, R, S…),
baris komentar `;;;`, dan jendela edit dengan tombol OK / Cancel / Apply / Disable / Comment / Copy / Remove.
Di HP setiap jendela tampil layar penuh, dan jendela yang terbuka bisa dipindah lewat taskbar di bawah.

## Fitur
- **Login**: Connect To, Login, Password, Keep Password, daftar **Managed** (router tersimpan) dan **Neighbors** (cari router di jaringan lewat MNDP, seperti Winbox).
- **Protokol**: API port 8728 (RouterOS **v6 & v7**), REST HTTP/HTTPS (RouterOS **v7.1+**).
- **Menu**: Interfaces (rate Tx/Rx live), Wireless, Bridge, **PPP** (Secrets, Active, Profiles, PPPoE Server),
  IP (ARP, Addresses, DHCP Client/Server/Leases, DNS, **Firewall** Filter/NAT/Mangle/Address List,
  **Hotspot** Users/Profiles/Active, Pool, Neighbors, Routes, Services), System (Clock, Identity, Packages,
  Resources, RouterBOARD, Scheduler, Scripts, Users, Reboot, Shutdown), **Queues** (Simple/Tree/Types, rate live),
  Files, Log (live), RADIUS, Tools (Ping, Netwatch), **New Terminal**.
- **Mode Demo** untuk mencoba semua menu tanpa router.

## Cara membuat APK (tanpa Android Studio) — lewat GitHub
1. Buat akun di github.com (gratis), lalu buat repository baru (mis. `mobibox`).
2. Klik **Add file → Upload files**, lalu seret **semua isi folder ini** (termasuk folder `.github`) dan klik **Commit**.
   - Jika folder `.github` tidak ikut ter-upload, buat file baru lewat **Add file → Create new file** dengan nama
     `.github/workflows/build-apk.yml` lalu tempel isi file tersebut.
3. Buka tab **Actions** → workflow **Build APK** akan berjalan otomatis (±3–5 menit).
   Jika tidak jalan, pilih **Build APK → Run workflow**.
4. Setelah selesai (centang hijau), buka run tersebut → bagian **Artifacts** → unduh **MobiBox-APK** (zip berisi `app-debug.apk`).
5. Pindahkan `app-debug.apk` ke HP, buka, izinkan **Install dari sumber tidak dikenal**, lalu install.

Alternatif: buka folder ini dengan **Android Studio** → *Build → Build APK(s)*.

## Persiapan di router
Pilih salah satu:

**API 8728 (v6 & v7, paling disarankan)**
```
/ip service enable api
/ip service set api address=192.168.88.0/24     # batasi hanya dari jaringan admin
```

**REST HTTP / HTTPS (RouterOS v7.1+)**
```
/ip service enable www          # REST via http port 80
/ip service enable www-ssl      # REST via https port 443 (butuh sertifikat)
```

Disarankan membuat user khusus, mis.:
```
/user add name=teknisi group=full password=PasswordKuat
```

## Catatan keamanan
- API 8728 dan REST HTTP **tidak terenkripsi**. Gunakan hanya di LAN, lewat VPN, atau batasi alamatnya (`address=`) di `/ip service`.
  Jangan buka port ini ke internet.
- Untuk HTTPS, aplikasi menerima sertifikat self-signed milik router (agar bisa terhubung tanpa sertifikat resmi).
- Jika **Keep Password** dicentang, password disimpan di penyimpanan aplikasi di HP.

## Keterbatasan
- Tidak bisa login via **MAC address** (layer 2) seperti Winbox — butuh IP.
- Tidak memakai port Winbox 8291 (protokolnya tertutup); aplikasi memakai API resmi.
- Di Terminal, perintah `... print` jalan di v6 & v7; perintah lain dijalankan sebagai script dan hasilnya hanya tampil di RouterOS v7.
- `index.html` bisa juga dibuka di browser untuk **Mode Demo**, tetapi browser memblokir koneksi langsung ke router (CORS),
  jadi koneksi sungguhan hanya lewat APK.

## Struktur
```
app/src/main/assets/index.html          UI (HTML/JS) — tampilan Winbox
app/src/main/java/.../MainActivity.java  WebView + jembatan ke router
app/src/main/java/.../RosApi.java        Protokol RouterOS API 8728 (login baru & lama)
app/src/main/java/.../RosRest.java       Klien REST v7
app/src/main/java/.../Mndp.java          Pencarian Neighbors (MNDP)
.github/workflows/build-apk.yml          Build APK otomatis di GitHub
```
