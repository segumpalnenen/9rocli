# 9Rocli

9Rocli adalah aplikasi Android native untuk menjalankan **9Router** dan **Claude CLI asli** langsung di HP, tanpa Termux dan tanpa komputer.

UI ditulis dengan Kotlin dan Jetpack Compose. Mesin di dalamnya adalah Linux ARM64 mini: aplikasi mengunduh PRoot dan rootfs Ubuntu Base, lalu memasang Node.js, 9Router, dan Claude Code di dalam guest Ubuntu tersebut. Claude diarahkan ke 9Router lokal di `http://127.0.0.1:20128`.

## Syarat

- HP ARM64 (arm64-v8a), Android 8.0 (API 26) atau lebih baru
- RAM minimal 4 GB disarankan
- Storage kosong sekitar 2500000000 byte untuk runtime dan cache
- Internet stabil untuk setup pertama dan untuk memakai provider AI

## Cara pakai

1. Buka 9Rocli pertama kali: aplikasi langsung masuk layar installer, bukan Beranda. Tekan **Pasang Sekarang**. Setup bertahap: komponen PRoot, Ubuntu ARM64, paket dasar, Node.js, 9Router, Claude CLI. Tahap yang sudah selesai tidak diulang bila proses putus; membuka aplikasi lagi kembali ke installer untuk melanjutkan. Setelah selesai, aplikasi otomatis masuk tab **Chat** dan 9Router menyala sendiri.
2. 9Router juga menyala sendiri setiap aplikasi dibuka selama runtime sudah terpasang. Tombol **Mulai 9Router** / **Berhenti** manual tetap ada di tab **Beranda**.
3. Buka tab **Dashboard**, login provider AI di dashboard 9Router, lalu atur Claude Code dari menu CLI Tools dan tekan Apply. Langkah Apply ini **wajib sebelum chat pertama**: 9Router versi ini mewajibkan API key (`requireApiKey=true`), jadi token placeholder bawaan aplikasi ditolak sampai Apply menulis key asli ke konfigurasi Claude. Provider, model, dan API key sepenuhnya diatur di dashboard; aplikasi tidak punya field API key atau model dan tidak menimpa konfigurasi dari dashboard.
4. Tab **Chat** adalah terminal asli Claude CLI: list sesi, **Sesi Baru** membuka terminal menjalankan `claude` di `/root/workspace`, tap sesi lama membuka terminal `claude --resume <sessionId>`. Di dalam terminal semua perintah slash Claude (`/resume`, `/model`, `/clear`, dan lain-lain) bekerja seperti di desktop karena yang jalan adalah TUI aslinya. Kembali ke list sesi tidak membunuh Claude; terminal yang masih berjalan ditandai di list dan bisa dibuka lagi menyambung ke proses yang sama. Membuka sesi lain saat satu terminal masih berjalan meminta konfirmasi untuk mengakhiri yang lama. Baris tombol di atas keyboard menyediakan Esc, Tab, Ctrl (untuk tombol berikutnya), panah, Enter, Ctrl+C, dan Tempel; geser terminal ke bawah untuk melihat scrollback. Toggle **Claude boleh mengubah file** memakai mode `acceptEdits`.
5. Tab **Terminal** menjalankan perintah bebas di bash Ubuntu guest, folder awal `/root/workspace`.
6. Tab **Log** menampilkan log pemasangan dan 9Router.

Folder kerja bersama ada di `/root/workspace` di dalam guest, terhubung ke folder `workspace` di penyimpanan internal aplikasi.

## Arsitektur

- `targetSdk 28` disengaja, mengikuti pola Termux, supaya aplikasi boleh mengeksekusi binary di folder datanya sendiri. Di target SDK yang lebih baru Android memblokir eksekusi dari folder data aplikasi.
- PRoot menjalankan guest Ubuntu sebagai fake root (`-0`) dengan `--link2symlink` dan `--kill-on-exit`, bind `/dev`, `/proc`, `/sys`, dan folder kerja.
- 9Router berjalan sebagai foreground service Android supaya tidak dibunuh saat aplikasi di latar, dijalankan dengan flag resmi CLI `--port 20128 --host 127.0.0.1 --no-browser --log --skip-update` supaya tidak membuka menu interaktif (menu itu langsung keluar tanpa TTY) dan hanya mendengarkan di localhost, tidak terekspos ke jaringan lokal. Stdin proses ditahan tetap terbuka selama service jalan. Health-check berkala ke endpoint resmi `GET http://127.0.0.1:20128/api/health` (cadangan `GET /` bila endpoint itu gagal) dengan timeout 5000 ms menentukan status siap; hasilnya dicatat ke tab Log saat status berubah dan tiap 15000 ms selama gagal, lengkap dengan kode HTTP atau jenis exception dan lama respons. Bila proses hidup tapi health gagal beruntun 60000 ms, watchdog menyalakan ulang 9Router maksimal 2 kali, lalu berhenti dengan status Tidak merespons dan menunggu tombol Mulai manual; berhenti manual oleh user tidak dilawan watchdog maupun auto-start. Status yang ditampilkan manusiawi (Menyalakan, Berjalan dashboard siap, Tidak merespons menyalakan ulang, Berhenti) dan baris bising seperti `[AUTH] Invalid API key` tidak dijadikan baris status utama, walau tetap tercatat di Log. Node guest dibatasi `NODE_OPTIONS=--max-old-space-size=768` supaya heap 9Router tidak membengkak sampai dibunuh Android di HP RAM kecil; 768 dipilih di atas 512 supaya dashboard Next.js yang besar tidak gampang OOM, dan batas ini bisa ditinjau lagi dari log bila muncul error heap.
- Dashboard dibuka di WebView dalam aplikasi langsung ke `http://127.0.0.1:20128/dashboard`, dengan cookie sesi login diterima dan di-flush, user agent Chrome mobile bersih (tanpa token `; wv` WebView dan tanpa mengaku desktop) supaya dashboard memakai layout responsif HP, force dark WebView dimatikan eksplisit (`FORCE_DARK_OFF` dan algorithmic darkening mati di API 33+) supaya halaman dashboard yang sudah gelap tidak dihitamkan algoritma darkening ROM mode gelap, meta viewport dipaksa `width=device-width, initial-scale=1` dan scroll dikembalikan ke 0,0 setelah halaman selesai dimuat, `textZoom` 100, latar WebView eksplisit gelap, tanpa wide viewport/overview mode, WebView tanpa clip Compose dan dengan layer hardware, cache dibersihkan sebelum muat pertama dan saat tombol Muat Ulang, dan pemuatan otomatis hanya sekali per transisi health check menjadi sehat. Tombol **Buka di Browser** di header Dashboard membuka alamat yang sama di browser sistem sebagai jalan keluar yang selalu tersedia. URL lokal tetap di WebView; URL eksternal seperti OAuth provider dibuka di browser sistem, termasuk dari popup `window.open`. Console JavaScript, error jaringan, dan error HTTP dashboard dicatat ke tab Log dengan awalan `[dashboard]`, URL di log dipotong maksimal 120 karakter supaya error tracker eksternal seperti Google Analytics tidak memenuhi log. Sekitar 1500 ms setelah halaman lokal selesai dimuat, diagnostik DOM dicatat sekali per muatan dengan awalan `[dashboard-dom]`: judul, URL, ukuran viewport, panjang teks body, 200 karakter pertama teks, ukuran scroll, rect body, elemen pertama yang terlihat (tag dan rect), dan jumlah elemen body, untuk membedakan halaman yang benar-benar kosong dari konten yang ada tapi tidak terlihat. Cleartext HTTP hanya diizinkan ke `127.0.0.1` dan `localhost` lewat network security config.
- Chat memakai terminal PTY asli, bukan bubble stream-json. List sesi dibaca dari file jsonl guest `~/.claude/projects/<cwd-terkode>/*.jsonl` langsung dari rootfs. Sesi baru menjalankan `exec claude` dan sesi lama `exec claude --resume <sessionId>` di dalam guest, keduanya di folder `/root/workspace`. Toggle mengubah file memetakan ke `--permission-mode acceptEdits`; tanpa toggle mode bawaan Claude, dan `bypassPermissions` tidak dipakai. Satu sesi terminal aktif dipertahankan di memori aplikasi: keluar ke list sesi atau pindah tab tidak membunuh proses Claude, membuka lagi menyambung ke terminal yang sama, dan membuka sesi lain saat terminal lama masih berjalan meminta konfirmasi untuk mengakhirinya.
- PTY disediakan helper native kecil `native/ptyhelper.c` (C, tanpa dependensi): membuka PTY dengan `posix_openpt(O_RDWR|O_NOCTTY)`, `grantpt` (kegagalannya dicatat lalu dilanjutkan, devpts Android umumnya tidak membutuhkannya), `unlockpt`/`ptsname`, fork, `setsid`, `TIOCSCTTY`, menduplikasi slave PTY ke stdin/stdout/stderr anak, lalu exec perintah guest (PRoot dan seterusnya), sehingga `isatty` benar dan TUI Claude berjalan apa adanya. Proses induk helper me-relay byte dua arah antara pipe aplikasi dan master PTY dengan `poll`, buffer non-blocking, dan meneruskan kode keluar anak. Ukuran awal terminal diberikan sebagai argumen `libptyhelper.so <kolom> <baris> -- <perintah...>`; perubahan ukuran dikirim aplikasi lewat baris kontrol khusus di stdin berbentuk `ESC ] 9rocli-resize ; <baris> ; <kolom> BEL` yang diintersep helper (state machine per byte, termasuk bila terpotong antar chunk) dan diterapkan dengan ioctl `TIOCSWINSZ`, yang memicu SIGWINCH di guest. Urutan kontrol ini tidak diteruskan ke Claude.
- Helper dikompilasi dengan clang Android NDK target `aarch64-linux-android26` (sesuai minSdk 26), link dinamis ke libc bionic dengan interpreter `/system/bin/linker64`, dan dikemas sebagai `app/src/main/jniLibs/arm64-v8a/libptyhelper.so` dengan `extractNativeLibs=true` dan legacy packaging JNI, supaya bisa dieksekusi dari `nativeLibraryDir`. Di v0.5 helper masih biner statis glibc (`aarch64-linux-gnu-gcc -static`) dan di HP user langsung mati kode keluar 159, yaitu 128 + 31 atau SIGSYS, sebelum output apa pun: startup glibc statis memanggil syscall yang diblokir seccomp aplikasi Android. Helper bionic adalah biner Android yang benar untuk proses anak aplikasi. Biner hasil build ikut ter-commit supaya build lokal langsung jalan, dan workflow CI memasang `ndk;26.3.11579264` lalu membangun ulang helper dari sumber sebelum `assembleDebug`, jadi APK CI selalu memakai helper yang baru dikompilasi dari `ptyhelper.c`.
- Helper menulis penanda tahap ke stderr (helper mulai, ptmx terbuka, slave PTY, fork selesai, sebelum exec anak, dan errno bila exec gagal); aplikasi meneruskannya ke tab Log dengan awalan `[pty]`, bukan sebagai output terminal Claude. Bila Claude mati karena sinyal, status menyebut nama sinyalnya, misalnya berhenti karena sinyal SIGSYS (31), bukan hanya kode keluar 159. Bila tidak ada penanda sama sekali di Log, helper mati sebelum `main` berjalan.
- Emulator terminal ditulis sendiri di Kotlin (`TerminalEmulator.kt`, tanpa dependensi Android): grid sel dengan warna depan/belakang 16 warna, 256 warna, dan truecolor SGR, atribut bold/dim/italic/underline/reverse/strikethrough, gerakan kursor CSI, erase display/line/chars, insert/delete lines/chars, scroll region, save/restore cursor, alternate screen 1049/47/1047, visibilitas kursor, bracketed paste dan application cursor keys yang dicatat untuk input, OSC judul/hyperlink diabaikan dengan aman, charset line drawing DEC, karakter lebar CJK/emoji dan combining marks, dekode UTF-8 yang aman terpotong antar chunk, scrollback 2000 baris, dan jawaban query terminal DA/DSR/ukuran teks/kitty keyboard. Render Compose Canvas monospace 12sp menghitung kolom/baris dari ukuran layar dan mengirim resize ke PTY saat berubah, termasuk saat keyboard muncul. Input berasal dari keyboard sistem lewat field teks tersembunyi (commit text IME diterjemahkan jadi byte terminal, backspace jadi DEL, Enter jadi CR), key event keyboard fisik (panah, Home/End, PageUp/PageDown, Insert/Delete, F1-F12, kombinasi Ctrl/Alt), baris tombol khusus, dan paste clipboard sebagai bracketed paste bila mode itu aktif.
- Konfigurasi provider, model, dan API key milik dashboard 9Router (menu CLI Tools, Claude Code, Apply menulis `~/.claude/settings.json` di guest). Aplikasi tidak memaksa environment `ANTHROPIC_AUTH_TOKEN`/`ANTHROPIC_MODEL` dan tidak memakai flag `--model`. Hanya bila `settings.json` belum ada atau belum punya `ANTHROPIC_BASE_URL`, aplikasi menulis settings bawaan sekali (merge, tidak menghapus isi lain): `ANTHROPIC_BASE_URL=http://127.0.0.1:20128` dan token placeholder lokal `9rocli-local`, tanpa model. Bila file sudah berisi konfigurasi dashboard, aplikasi tidak menyentuhnya.
- Claude Code dipasang dengan installer resmi `curl -fsSL https://claude.ai/install.sh | bash` di dalam guest Ubuntu, karena guest adalah Linux glibc ARM64 sungguhan sehingga binary resmi Anthropic berjalan apa adanya. Jalur npm juga mungkin, tetapi installer resmi adalah jalur yang direkomendasikan Anthropic dan memperbarui dirinya sendiri.

## Komponen yang di-pin

Semua unduhan setup pertama diverifikasi SHA256 sebelum dipakai. Unduhan diulang sampai 3 kali bila gagal.

| Komponen | URL | SHA256 |
| --- | --- | --- |
| proot 5.1.107.106 aarch64 | https://packages.termux.dev/apt/termux-main/pool/main/p/proot/proot_5.1.107.106_aarch64.deb | `0ac16044ed235e085e9f18ad834ae96220ef46d60a81449b60a65aa18de7c5fa` |
| libtalloc 2.6.0 aarch64 | https://packages.termux.dev/apt/termux-main/pool/main/libt/libtalloc/libtalloc_2.6.0_aarch64.deb | `9e1a28ccd53d96cf3f45ee51275f006f642cada4ee551dc38a1a96d4978d753d` |
| libandroid-shmem 0.7 aarch64 | https://packages.termux.dev/apt/termux-main/pool/main/liba/libandroid-shmem/libandroid-shmem_0.7_aarch64.deb | `0da3a24d558b93c92bcf8d611e0826a99ff96e396b148e6cdf33b47c47c57ff6` |
| Ubuntu Base 24.04.3 arm64 | https://cdimage.ubuntu.com/ubuntu-base/releases/24.04/release/ubuntu-base-24.04.3-base-arm64.tar.gz | `7b2dced6dd56ad5e4a813fa25c8de307b655fdabc6ea9213175a92c48dabb048` |
| Node.js 22.14.0 linux-arm64 | https://nodejs.org/dist/v22.14.0/node-v22.14.0-linux-arm64.tar.xz | `08bfbf538bad0e8cbb0269f0173cca28d705874a67a22f60b57d99dc99e30050` |

9Router dipasang dari npm dengan `npm install -g 9router` dan Claude Code dari installer resmi Anthropic; keduanya mengikuti versi terbaru saat setup pertama, jadi tidak di-pin di tabel.

Binary PRoot dari repo Termux adalah ELF aarch64 dengan interpreter `/system/bin/linker64`, membutuhkan `libtalloc.so.2` dan `libandroid-shmem.so`; keduanya ikut diunduh dan dimuat lewat `LD_LIBRARY_PATH`. Loader PRoot bersifat statis dan diarahkan lewat `PROOT_LOADER`.

## UI Liquid Glass

Antarmuka memakai gaya glossy liquid: tema gelap dengan gradasi dan cahaya warna lembut di latar, kartu kaca semi-transparan dengan border terang tipis dan highlight di tepi atas, sudut membulat besar, dan tab bawah melayang berbentuk kapsul kaca. Blur latar sungguhan hanya dipakai pada lapisan cahaya latar dan hanya di API 31 ke atas; di bawah itu kaca semi-transparan tanpa blur. Layar Terminal, Log, dan Dashboard memakai permukaan gelap pekat supaya teks dan WebView tetap terbaca, dan blur tidak ditumpuk di banyak elemen supaya ringan di HP RAM kecil.

## Build

Di CI dan mesin biasa:

```bash
./gradlew assembleDebug
```

APK memuat helper PTY `libptyhelper.so` yang binernya ikut ter-commit. Untuk membangun ulang helper dari sumber perlu Android NDK (pasang lewat `sdkmanager "ndk;26.3.11579264"`; skrip mencari NDK di `ANDROID_NDK_HOME`, `ANDROID_NDK_ROOT`, `ANDROID_HOME/ndk`, `ANDROID_SDK_ROOT/ndk`, lalu `~/Android/Sdk/ndk`):

```bash
./native/build-ptyhelper.sh
./gradlew assembleDebug
```

Workflow GitHub Actions memasang Android NDK, membangun ulang helper dari `native/ptyhelper.c`, lalu membangun APK debug dan unit test pada setiap push ke `main`, dan mengunggah APK sebagai artifact.

`build.sh` adalah jalur build khusus VM pengembang proyek ini (JDK lokal dan proxy egress VM); di luar VM itu pakai `./gradlew` langsung.

## Batasan v0.6

- Chat adalah TUI Claude interaktif di PTY asli, tetapi emulator terminalnya tulisan sendiri yang secukupnya untuk TUI Ink: mouse reporting tidak diteruskan (tap hanya membuka keyboard, geser untuk scrollback), OSC 52 clipboard dan hyperlink tidak ditangani, synchronized output (mode 2026) diabaikan sehingga frame parsial bisa terlihat sesaat, dan rangkaian emoji ZWJ digambar sebagai beberapa sel. Tab Terminal perintah bebas tetap sekali jalan tanpa PTY.
- Di HP user v0.5 terminal langsung selesai kode keluar 159 (SIGSYS) tanpa output, diduga helper statis glibc diblokir seccomp Android. v0.6 mengganti helper menjadi biner bionic NDK dan menambah penanda tahap `[pty]` di Log, tetapi sembuhnya belum terbukti sampai dites di HP user.
- Input keyboard sistem melewati field teks tersembunyi; perilaku IME (komposisi, saran kata) bisa berbeda antar keyboard dan belum terverifikasi di HP user, begitu juga render TUI Ink, resize saat keyboard muncul, dan kelancaran mengetik langsung. Vonisnya tes di HP.
- Belum ada tombol update runtime; memasang ulang runtime berarti menghapus data aplikasi. Update APK tidak menghapus runtime dan sesi yang sudah ada.
- Dashboard 9Router adalah WebView ke server lokal, bukan UI native. Di HP user dashboard masih blank gelap sampai v0.5 padahal HTML termuat, JavaScript analytics jalan, dan scrollbar WebView terlihat, jadi halaman punya ukuran lebih besar dari viewport tapi visualnya kosong. v0.6 mematikan force dark WebView secara eksplisit (`WebSettingsCompat.setForceDark` FORCE_DARK_OFF dan `setAlgorithmicDarkeningAllowed(false)` di API 33+) karena algoritma darkening bisa membuat halaman yang sudah gelap jadi hitam polos di ROM mode gelap, memaksa meta viewport `width=device-width, initial-scale=1` dan scroll ke 0,0 setelah halaman selesai, `textZoom` 100, latar WebView eksplisit, layer perangkat lunak (`LAYER_TYPE_SOFTWARE`, surface hardware WebView di custom ROM bisa hitam polos sementara scrollbar tetap tergambar), WebView match parent dan visible, panel pembungkus tanpa clip, dan memperluas diagnostik `[dashboard-dom]` dengan rect body, ukuran scroll, dan elemen pertama yang terlihat. Semua ini belum terbukti di HP sampai dites dan baris `[dashboard-dom]` dikirim; tombol Buka di Browser tetap jalan keluarnya.
- Hanya ARM64. HP 32-bit tidak didukung.
- Runtime guest adalah PRoot, bukan virtualisasi: performa di bawah Linux asli dan bukan batas keamanan keras. Jalankan hanya kode yang dipercaya.

## Rencana fase 2

- Mouse reporting dan seleksi teks terminal
- Update runtime dan komponen dari dalam aplikasi
- Pilihan folder kerja dari penyimpanan bersama lewat Storage Access Framework
- Notifikasi dan kontrol 9Router yang lebih lengkap
