# CampusNav studio denah (prototipe lokal)

Jalankan dari root repo dengan Python yang mempunyai OpenCV dan NumPy:

```sh
/home/aezersx/files/University/train/.venv-yolo/bin/python tools/showcase/server.py
```

Buka <http://127.0.0.1:8766> pada komputer yang sama. Server hanya mendengarkan localhost. Foto upload diproses di memori dan tidak disimpan. Label arah yang sudah dibuat di `tools/pose_labeler/pose_annotations.json` dibaca langsung; tidak ditulis atau dipindahkan. Pencarian ORB membandingkan foto dengan referensi berlabel arah, termasuk yang sumbernya perkiraan. Nilai inlier adalah statistik pencocokan, bukan akurasi atau probabilitas. Arah dan gambar yang dikembalikan milik referensi, bukan pose foto query. Jangan menyimpulkan lokasi dari kecocokan ini.

Titik awal simulasi dipilih manual pada node atau daftar. Rute memakai graf dan jarak dari `app/src/main/assets/object_depth/map.json`; hanya tujuan dengan waypoint yang dapat dipilih. Semua rute dan waypoint masih draft. Koordinat di atas foto menunjukkan titik yang dipilih manual, bukan estimasi dari foto. Ruangan gambar disimpan di browser, bukan pada peta Android; ekspor JSON untuk cadangan dan impor akan mengganti daftar lokal setelah konfirmasi. Dimensi berorientasi sumbu X/Y, tanpa rotasi. Letakkan sudut kiri bawah dengan klik; ukuran harus muat pada kanvas. Ruangan belum memiliki pintu dan tidak menjadi tujuan navigasi.

Denah berasal dari CSV ukuran lorong dan interpretasi koneksinya, tidak otomatis terbukti akurat. Periksa perbedaan jarak A (CSV 18 m vs denah 7 m) dan peringatan lain pada map.json. Lihat `TODO.md` untuk pekerjaan dan verifikasi yang belum dilakukan.
