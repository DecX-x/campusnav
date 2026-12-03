const $ = id => document.getElementById(id);
let data, current = null, dirty = false, lastFilter = '', editRevision = 0, page = 0, saving = false;
const pageSize = 50;
const ns = 'http://www.w3.org/2000/svg';
const text = (id, value) => $(id).textContent = value;
const num = id => $(id).value === '' ? null : Number($(id).value);
const filtered = () => data.photos.filter(p => $('filter').value && p.session === $('filter').value);

function setFolderHeading(photos) {
  const known=photos.map(p=>data.labels[p.id]?.heading_degrees).filter(value=>value != null);
  const values=[...new Set(known)];
  const angle=known.length===photos.length && values.length===1 ? values[0] : null;
  $('heading').value=angle == null ? '' : [0,90,180,270].includes(angle) ? String(angle) : 'custom';
  $('angle').value=angle != null && ![0,90,180,270].includes(angle) ? angle : '';
  $('angle-label').hidden=$('heading').value!=='custom';
  text('folder-summary', photos.length ? `Folder ${$('filter').value} · ${photos.length} foto · ${known.length} sudah punya arah.` : 'Pilih folder terlebih dahulu. Foto di tengah hanya sebagai referensi.');
  $('save').disabled=saving || !photos.length;
}

function renderMap() {
  const svg = $('map'); svg.replaceChildren();
  const nodes = Object.fromEntries(data.map.nodes.map(n => [n.id, n]));
  for (const edge of data.map.edges) {
    const a = nodes[edge.from], b = nodes[edge.to]; if (!a || !b) continue;
    const line = document.createElementNS(ns, 'line');
    for (const [key, val] of Object.entries({x1:a.x,y1:-a.y,x2:b.x,y2:-b.y})) line.setAttribute(key,val);
    svg.append(line);
  }
}

function renderList() {
  const list = $('photo-list'); list.replaceChildren();
  const photos = filtered();
  const pages = Math.max(1, Math.ceil(photos.length / pageSize));
  page = Math.min(page, pages - 1);
  text('page-count', `${page + 1} / ${pages}`);
  $('page-prev').disabled = page === 0; $('page-next').disabled = page >= pages - 1;
  if (!photos.length) { const el = document.createElement('p'); el.className='empty'; el.textContent='Tidak ada foto pada sesi ini.'; list.append(el); }
  for (const p of photos.slice(page * pageSize, (page + 1) * pageSize)) {
    const b = document.createElement('button'); b.type='button'; b.className='photo-row' + (p.id === current?.id ? ' active' : '');
    const img=document.createElement('img'); img.src='/api/photo?id='+encodeURIComponent(p.id); img.alt=''; img.loading='lazy';
    const title=document.createElement('span'); title.textContent=p.id.split('/').pop();
    const detail=document.createElement('small'); detail.textContent=p.session+' · '+(data.labels[p.id]?.heading_degrees != null ? 'arah tersimpan' : 'belum diisi'); title.append(detail);
    b.append(img,title); b.addEventListener('click',()=>select(p)); list.append(b);
  }
  const folders = new Map();
  for (const photo of data.photos) {
    if (!folders.has(photo.session)) folders.set(photo.session, []);
    folders.get(photo.session).push(data.labels[photo.id]?.heading_degrees);
  }
  const saved=[...folders.values()].filter(values=>values.every(v=>v!=null) && new Set(values).size===1).length;
  text('progress', `${saved} / ${folders.size} folder sudah satu arah`);
}

function select(photo) {
  if (!photo) return;
  current=photo; const label=data.labels[photo.id] || {};
  text('photo-name',photo.id.split('/').pop());
  text('photo-meta',`${photo.session} · ${photo.class || 'kelas tidak tersedia'} · ${photo.distance_m == null ? 'jarak tidak tersedia' : 'jarak objek '+photo.distance_m+' m'}`);
  text('photo-state',label.heading_degrees != null ? 'Arah tersimpan' : 'Belum diisi');
  $('photo').src='/api/photo?id='+encodeURIComponent(photo.id);
  const box=$('box'); box.hidden=!Array.isArray(photo.bbox) || photo.bbox.length!==4;
  if (!box.hidden) { const [x,y,w,h]=photo.bbox; Object.assign(box.style,{left:`${x*100}%`,top:`${y*100}%`,width:`${w*100}%`,height:`${h*100}%`}); }
  const list=filtered(), index=list.findIndex(p=>p.id===photo.id);
  if (index >= 0) page = Math.floor(index / pageSize);
  text('photo-count',`${index+1} / ${list.length}`); $('previous').disabled=index<=0; $('next').disabled=index<0||index>=list.length-1;
  renderMap(); renderList();
}

async function start() {
  try {
    const res=await fetch('/api/data'); if(!res.ok) throw new Error('Data tidak dapat dimuat'); data=await res.json();
    for (const session of [...new Set(data.photos.map(p=>p.session))]) { const option=document.createElement('option'); option.value=session; option.textContent=session; $('filter').append(option); }
    renderMap(); renderList(); setFolderHeading([]); text('photo-meta','Pilih folder untuk melihat foto.');
  } catch (error) { text('progress',error.message); }
}
$('filter').addEventListener('change',()=> {
  if (dirty && !confirm('Arah folder belum disimpan. Pindah folder?')) { $('filter').value=lastFilter; return; }
  lastFilter=$('filter').value; page=0; dirty=false; editRevision++; text('message','');
  const photos=filtered(); setFolderHeading(photos);
  if(photos.length) select(photos[0]); else {current=null; $('photo').removeAttribute('src'); $('box').hidden=true; text('photo-name','Pilih foto'); text('photo-meta','Pilih folder untuk melihat foto.'); text('photo-state','Belum dipilih'); text('photo-count',''); renderList();}
});
$('page-prev').addEventListener('click',()=>{if(page>0){page--;renderList();}});
$('page-next').addEventListener('click',()=>{if((page+1)*pageSize<filtered().length){page++;renderList();}});
$('previous').addEventListener('click',()=>select(filtered()[filtered().findIndex(p=>p.id===current?.id)-1]));
$('next').addEventListener('click',()=>select(filtered()[filtered().findIndex(p=>p.id===current?.id)+1]));
$('pose-form').addEventListener('input',()=>{dirty=true; editRevision++; $('angle-label').hidden=$('heading').value!=='custom';});
$('pose-form').addEventListener('submit',async event=>{
  event.preventDefault(); if(saving) return;
  const session=$('filter').value, photos=filtered(); if(!session || !photos.length) {text('message','Pilih folder terlebih dahulu.');return;}
  const heading=$('heading').value==='custom' ? num('angle') : num('heading');
  if (heading===null || !Number.isFinite(heading) || heading<0 || heading>=360) {text('message','Pilih arah yang diketahui, atau lewati foto ini.');return;}
  const changed=photos.filter(p=>data.labels[p.id]?.heading_degrees != null && data.labels[p.id].heading_degrees !== heading).length;
  const warning=changed ? ` ${changed} foto sudah punya arah berbeda dan akan diperbarui.` : '';
  if (!confirm(`Simpan arah ${heading}° untuk semua ${photos.length} foto di folder ${session}?${warning}`)) return;
  const savedRevision=editRevision;
  saving=true; $('save').disabled=true;
  try { const response=await fetch('/api/folder-heading',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({session,heading_degrees:heading})}); const result=await response.json(); if(!response.ok) throw new Error(result.error); Object.assign(data.labels,result.labels); if($('filter').value===session) { if(editRevision===savedRevision) {dirty=false; setFolderHeading(photos); text('message',`Arah tersimpan untuk ${result.count} foto.`);} else text('message','Arah sebelumnya tersimpan; perubahan baru belum disimpan.'); if(current) text('photo-state','Arah tersimpan'); } renderList(); }
  catch(error){if($('filter').value===session) text('message','Gagal menyimpan: '+error.message); else alert('Gagal menyimpan folder '+session+': '+error.message);} finally {saving=false; $('save').disabled=!$('filter').value;}
});
window.addEventListener('beforeunload', event=>{if(dirty){event.preventDefault(); event.returnValue='';}});
start();
