# CampusNav showcase dan builder — TODO

## Selesai / tahap prototipe
- [x] Baca label arah pengguna sebagai referensi visual, tanpa mengubah dataset atau labelnya.
- [x] Tampilkan denah draft, panjang ruas, tujuan yang punya waypoint, dan simulasi rute dari titik awal yang dipilih manual.
- [x] Builder persegi panjang: penempatan manual, nama, panjang/lebar meter, simpan lokal dan ekspor/impor JSON terpisah.
- [x] Pencocokan foto referensi ORB eksperimental; arah referensi bukan arah query dan bukan lokasi kamera.

## Perlu data dan verifikasi lapangan
- [ ] Periksa konflik jarak Ruangan A: CSV `panjang-garis-denah (3).csv` 1800 cm (18 m), `map.json` 7 m. Jangan memilih salah satu sebagai hasil pengukuran yang telah terverifikasi.
- [ ] Verifikasi arah/sambungan seluruh ruas, termasuk titik 3 dan cabang 06/07; denah masih `navigationReady: false`.
- [ ] Ukur batas, dimensi dan posisi ruangan, lebar koridor, pintu dan hubungan ke lorong; simpan sumber dan ketidakpastian tiap pengukuran.
- [ ] Konfirmasi waypoint dan aksesibilitas setiap tujuan; ruang G–K belum memiliki waypoint.
- [ ] Kalibrasi intrinsics kamera dan bangun peta fitur 3D yang disurvei serta diregistrasi ke denah.
- [ ] Uji estimasi pose dengan sesi independen, laporkan error posisi/arah, kegagalan dan jumlah sampel; jangan pakai untuk panduan berjalan sebelum tervalidasi.
- [ ] Tambahkan pintu/waypoint builder yang terhubung secara eksplisit dan validasi topologi; saat ini ruangan buatan hanya gambar, bukan tujuan rute.
- [ ] Tambahkan validasi tumpang tindih, edit/hapus individual, undo, rotasi/poligon, versioning dan penyimpanan bersama sebelum digunakan sebagai alat survei produksi.
- [ ] Uji seluruh alur pada perangkat nyata dan jaga aplikasi Android tetap terpisah dari showcase.
