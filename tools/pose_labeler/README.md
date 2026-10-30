# CampusNav: label posisi dan arah kamera

Jalankan pada komputer yang memiliki folder proyek ini:

```bash
python3 /home/aezersx/files/University/ta-object-depth/tools/pose_labeler/server.py
```

Buka <http://127.0.0.1:8765> di komputer yang sama. Server hanya menerima koneksi lokal. Tekan Ctrl+C di terminal untuk menghentikannya.

Pilih foto pada daftar; gunakan panah halaman untuk menjelajahi semua frame. Kotak, bila ada, adalah label objek yang sudah ada. Pilih posisi **kamera**, bukan posisi objek, dengan menekan denah atau mengisi X/Y. Arah merupakan arah pandang kamera pada saat foto diambil, relatif terhadap denah: 0° kanan, 90° atas, 180° kiri, 270° bawah. Catat sumber posisi dan sumber arah secara **terpisah**: `Diukur di lokasi` hanya bila nilai tersebut memang diukur, atau `Perkiraan` jika berdasarkan ingatan. Kalau tidak tahu, biarkan kosong. Label lama yang hanya menyimpan satu sumber perlu dikonfirmasi ulang; nilainya tidak otomatis dianggap diukur. Tekan **Simpan label foto** untuk setiap foto. Denah bawaan belum tervalidasi dan titik klik sendiri bukan pengukuran posisi. Daftar frame dibuat saat server mulai digunakan; restart server setelah menambahkan file.

Label disimpan di `tools/pose_labeler/pose_annotations.json` secara terpisah; file sumber dan anotasi YOLO tidak diubah. Data ini belum otomatis membuat model posisi atau mengubah aplikasi Android. Foto berbeda dari video/sesi yang sama saling berkorelasi, dan tidak boleh dianggap sebagai test independen. X/Y dan arah yang diisi perlu pemeriksaan serta foto baru dari sesi terpisah sebelum evaluasi lokalisasi.

## Eksperimen pencarian referensi visual

Setelah foto berlabel X, Y, dan arah tersedia, prototipe ORB dapat mencari foto yang mirip (menggunakan Python dengan OpenCV dan NumPy, misalnya environment `.venv-yolo` dalam `train`):

```bash
/home/aezersx/files/University/train/.venv-yolo/bin/python tools/pose_labeler/visual_match.py /path/foto-query.jpg --exclude-session nama_sesi_query
```

Ini hanya **pencarian foto referensi**, bukan PnP atau estimasi pose query. Posisi dan arah yang ditampilkan adalah milik foto referensi, bukan hasil pengukuran kamera query. Jangan menggunakannya untuk memulai navigasi. Default hanya memakai label dengan sumber posisi dan arah masing-masing berstatus diukur; `--include-estimated` dapat dipakai untuk eksplorasi yang harus ditandai sebagai perkiraan. Label lama dengan sumber tunggal tidak digunakan sampai masing-masing sumber dikonfirmasi. Perbedaan nama folder saja tidak membuktikan sesi independen.

## Eksperimen pose murni kamera

`visual_pose.py` mengimplementasikan ORB + pencocokan titik 2D–3D + PnP-RANSAC sebagai prototipe offline. Inputnya adalah peta titik 3D dan descriptor ORB yang sudah diregistrasi ke denah, serta intrinsics dan ukuran foto dari kalibrasi kamera. **Label X/Y/arah foto saja belum menjadi peta 3D**, sehingga file tersebut masih harus dibangun melalui rekonstruksi, skala, dan registrasi yang dicek terhadap pengukuran. Prototipe belum dihubungkan ke Android atau navigasi; quality threshold masih eksperimental. Tes `test_visual_pose.py` menggunakan geometri dan citra sintetis untuk menguji perhitungan, bukan mengukur akurasi di kampus.
