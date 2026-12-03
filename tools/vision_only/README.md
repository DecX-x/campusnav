# Uji foto saja

Jalankan dari root repo:

```sh
/home/aezersx/files/University/train/.venv-yolo/bin/python tools/vision_only/server.py --port 8767 --device 0
```

Buka <http://127.0.0.1:8767/preview.html> di komputer yang sama. Upload hanya diproses dalam memori. Server memverifikasi SHA-256 checkpoint dan menjalankan YOLO PyTorch lokal dengan conf 0,35, IoU 0,45, imgsz 640. Untuk CPU gunakan `--device cpu`.

`dataset.json` hanya berisi hasil YOLO yang telah dihitung, ID gambar, duplikat identik, garis denah, dan nama ruangan. File ini dibuat satu kali menggunakan `make_dataset.py` dari laporan sebelumnya, dengan daftar field yang diizinkan. Setiap foto dataset kini diproses ulang; ID foto digunakan hanya untuk membaca gambarnya, dan **tidak** dikirim ke fungsi lokalisasi. Skrip ekspor menolak menimpa file yang sudah ada. Denah adalah peta draft yang diberikan, bukan hasil deteksi.

Lokalisasi eksperimen memadukan YOLO, estimasi jarak dari profil, dan ORB untuk mencari foto referensi. Label arah referensi yang diperkirakan manusia digunakan sebagai **asumsi** arah foto query; ORB sendiri tidak mengukur orientasi query. Kamera diasumsikan berada di garis tengah koridor, jarak diasumsikan horizontal, dan kelas objek diasosiasikan dengan landmark pada denah draft. Kandidat yang tidak unik atau sensitif terhadap variasi jarak ditolak. Ambang ORB dan uji sensitivitas adalah heuristik, bukan peluang atau interval kepercayaan. Titik X/Y dan langkah hanya hipotesis, belum aman untuk navigasi; identitas kursi fisik dan lokasi landmark belum dikonfirmasi. Sistem tidak membaca input arah atau koordinat untuk foto query dan tidak menggunakan koreksi browser lama.

Referensi bisa berupa foto yang sama atau sesi yang sama dengan query, sehingga uji dataset ini tidak menunjukkan generalisasi maupun akurasi lokasi. Profil jarak dilatih pada sebagian sesi yang sama. Tidak tersedia ground truth posisi kamera untuk mengukur error; dibutuhkan peta visual terukur, kalibrasi kamera, dan pengujian sesi independen.
