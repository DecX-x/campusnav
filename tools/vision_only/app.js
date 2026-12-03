'use strict';
const $ = id => document.getElementById(id);
let dataset, currentEntries = [], objectUrl = null, requestId=0, positionResult=null, selectedRoom=null;
const noPosition = 'Posisi kamera belum tersedia';
// Recovery is separate from inference. Never modify or send browser data.
const oldStorageKey='campusnav.dataset-route.manual-positions.v1';
let oldBackup=null;
$('check-old').onclick=()=>{
  oldBackup=null;$('export-old').disabled=true;
  try {
    const raw=localStorage.getItem(oldStorageKey);
    if(raw===null){$('old-status').textContent='Tidak ada koreksi di browser dan alamat ini. Browser atau alamat lain dapat menyimpan data berbeda.';return;}
    oldBackup=raw;$('export-old').disabled=false;
    try{const data=JSON.parse(raw);if(!data||typeof data!=='object'||Array.isArray(data))throw Error('format');const valid=Object.values(data).filter(v=>v&&Array.isArray(v.position)&&v.position.length===2&&v.position.every(Number.isFinite));$('old-status').textContent=`Ditemukan ${valid.length} koreksi dengan koordinat. Unduh cadangan untuk diperiksa; belum digunakan saat deteksi.`;}
    catch(e){$('old-status').textContent='Data ada, tetapi formatnya tidak dapat dibaca. Unduh cadangan asli; data tidak diubah.';}
  }catch(e){$('old-status').textContent='Penyimpanan browser tidak dapat diakses.';}
};
$('export-old').onclick=()=>{if(oldBackup===null)return;const url=URL.createObjectURL(new Blob([oldBackup],{type:'application/json'}));const a=document.createElement('a');a.href=url;a.download='campusnav-koreksi-browser-cadangan.json';a.click();setTimeout(()=>URL.revokeObjectURL(url),1000);};
function renderDetections(detections){
  const list=$('detections');list.replaceChildren();
  if(!detections.length){list.textContent='Tidak ada objek pada threshold 0,35.';return;}
  for(const d of detections){let row=document.createElement('div');row.className='detection-row';let name=document.createElement('span');name.textContent=d.class;let score=document.createElement('strong');score.textContent=(d.confidence*100).toFixed(1)+'% confidence';row.append(name,score);list.append(row);}
}
function mapElement(type,attrs){const el=document.createElementNS('http://www.w3.org/2000/svg',type);for(const [k,v] of Object.entries(attrs))el.setAttribute(k,v);$('map').append(el);return el;}
function renderMap(){
  $('map').replaceChildren();for(const s of dataset.map_segments)mapElement('line',{x1:s.start.x,y1:-s.start.y,x2:s.end.x,y2:-s.end.y});
  if(selectedRoom?.path?.length)mapElement('polyline',{points:selectedRoom.path.map(p=>p[0]+','+(-p[1])).join(' '),fill:'none',stroke:'#1c6579','stroke-width':'.5'});
  if(positionResult?.position)mapElement('circle',{cx:positionResult.position[0],cy:-positionResult.position[1],r:'.7',fill:'#1c6579',class:'position'});
}
function renderRooms(){
  const list=$('rooms');list.replaceChildren();for(const room of dataset.rooms){const result=positionResult?.rooms?.find(r=>r.id===room.id);let b=document.createElement('button');b.type='button';b.className='room';b.setAttribute('aria-pressed',String(selectedRoom?.id===room.id));let name=document.createElement('span');name.textContent=room.name;let value=document.createElement('span');value.textContent=result?.steps!=null?`${result.steps} langkah · ${result.distance_m.toFixed(1)} m`:'—';value.title=result?.status||noPosition;b.append(name,value);b.onclick=()=>{selectedRoom=result||null;renderRooms();renderMap()};list.append(b);}
}
function renderPose(result){
  positionResult=result;selectedRoom=result?.rooms?.find(r=>r.steps!=null)||null;
  const p=result?.position,visual=result?.visual_reference?.best,ex=result?.experiment;
  $('pose-title').textContent=p?`X ${p[0].toFixed(2)} m · Y ${p[1].toFixed(2)} m — hipotesis eksperimen`:`Posisi belum tersedia · ${result?.reason||'Menunggu hasil'}`;
  $('pose-detail').textContent=(visual?`Foto referensi: ${visual.id} (${visual.inliers} kecocokan). Label arah ${visual.heading}° dipakai sebagai asumsi, bukan arah kamera terukur. `:'')+(ex?`Jarak objek ${ex.range_m.toFixed(2)} m${ex.range_extrapolated?' (ekstrapolasi)':''}; ${ex.candidate_count} kandidat. `:'')+'Belum divalidasi; jangan dipakai navigasi.';
  renderRooms();renderMap();
}
async function runImage(url,body,contentType,id){
  const response=await fetch(url,{method:'POST',headers:{'Content-Type':contentType},body});const result=await response.json();if(!response.ok)throw Error(result.error||'Deteksi gagal.');if(id!==requestId)return false;
  $('photo').src=result.preview_data_url;renderDetections(result.detections);renderPose(result);return true;
}
function showDataset(){
  const index=Number($('image').value),entry=dataset.images[index];
  if(objectUrl){URL.revokeObjectURL(objectUrl);objectUrl=null;}
  $('photo').src=entry.preview;$('photo-name').textContent=entry.image+(entry.exact_duplicate_of?' · identik dengan '+entry.exact_duplicate_of:'');
  renderDetections(entry.detections);
  const idx=$('image').selectedIndex;$('photo-count').textContent=`${idx+1} / ${currentEntries.length}`;
  $('previous').disabled=idx===0;$('next').disabled=idx===currentEntries.length-1;
  for(const b of $('thumbnails').children){let selected=b.dataset.index===$('image').value;b.classList.toggle('active',selected);b.setAttribute('aria-pressed',String(selected));}
  const id=++requestId;renderPose(null);$('pose-title').textContent='Memproses foto dataset…';
  runImage('/api/dataset-detect',JSON.stringify({image:entry.image}),'application/json',id).catch(error=>{if(id===requestId){$('pose-title').textContent='Gagal memproses foto';$('pose-detail').textContent=error.message;}});
}
function selectFolder(){
  $('image').replaceChildren();$('thumbnails').replaceChildren();currentEntries=dataset.images.map((entry,index)=>({entry,index})).filter(x=>x.entry.folder===$('folder').value);
  for(const {entry,index} of currentEntries){const o=document.createElement('option');o.value=index;o.textContent=entry.image.split('/').pop();$('image').append(o);const b=document.createElement('button');b.type='button';b.className='thumb';b.dataset.index=index;b.setAttribute('aria-label','Pilih '+o.textContent);const img=document.createElement('img');img.src=entry.preview;img.alt='';img.loading='lazy';b.append(img);b.onclick=()=>{$('image').value=index;showDataset();};$('thumbnails').append(b);}
  showDataset();
}
async function initialize(){
  const response=await fetch('/dataset.json');if(!response.ok)throw Error('Data dataset tidak tersedia.');dataset=await response.json();
  const unique=dataset.images.filter(x=>!x.exact_duplicate_of);$('image-total').textContent=unique.length;$('detection-total').textContent=`${unique.filter(x=>x.detections.length).length} / ${unique.length}`;
  for(const f of new Set(dataset.images.map(x=>x.folder))){let o=document.createElement('option');o.value=f;o.textContent=f;$('folder').append(o);}
  renderMap();renderRooms();
  $('folder').onchange=selectFolder;$('image').onchange=showDataset;
  $('previous').onclick=()=>{if($('image').selectedIndex>0){$('image').selectedIndex--;showDataset();}};
  $('next').onclick=()=>{if($('image').selectedIndex<$('image').options.length-1){$('image').selectedIndex++;showDataset();}};
  selectFolder();
}
$('upload-form').onsubmit=async event=>{
  event.preventDefault();const file=$('upload').files[0];if(!file)return;
  if(file.size>10*1024*1024){$('upload-status').textContent='Foto terlalu besar; maksimal 10 MB.';return;}
  const id=++requestId;$('detect-button').disabled=true;$('upload-status').textContent='Memproses foto dengan YOLO dan referensi visual…';renderPose(null);$('pose-title').textContent='Memproses foto upload…';
  if(objectUrl)URL.revokeObjectURL(objectUrl);objectUrl=URL.createObjectURL(file);$('photo').src=objectUrl;$('photo-name').textContent='Upload: '+file.name;$('photo-count').textContent='Foto upload';renderDetections([]);
  try{const displayed=await runImage('/api/detect',file,'application/octet-stream',id);if(!displayed)return;
    if(objectUrl)URL.revokeObjectURL(objectUrl);objectUrl=null;$('photo-name').textContent='Upload: '+file.name;$('photo-count').textContent='Foto upload';
    for(const b of $('thumbnails').children){b.classList.remove('active');b.setAttribute('aria-pressed','false');}$('upload-status').textContent='Selesai. Periksa status posisi eksperimen.';
  }catch(error){if(id===requestId){$('upload-status').textContent='Gagal: '+error.message;$('pose-title').textContent='Gagal memproses foto';}}
  finally{$('detect-button').disabled=false;}
};
initialize().catch(error=>{$('upload-status').textContent='Gagal memuat dataset: '+error.message;});
