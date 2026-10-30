const $ = id => document.getElementById(id);
let data, current = null, dirty = false, lastFilter = '', editRevision = 0, page = 0;
const pageSize = 50;
const ns = 'http://www.w3.org/2000/svg';
const text = (id, value) => $(id).textContent = value;
const num = id => $(id).value === '' ? null : Number($(id).value);
const filtered = () => data.photos.filter(p => !$('filter').value || p.session === $('filter').value);

function renderMap() {
  const svg = $('map'); svg.replaceChildren();
  const nodes = Object.fromEntries(data.map.nodes.map(n => [n.id, n]));
  for (const edge of data.map.edges) {
    const a = nodes[edge.from], b = nodes[edge.to]; if (!a || !b) continue;
    const line = document.createElementNS(ns, 'line');
    for (const [key, val] of Object.entries({x1:a.x,y1:-a.y,x2:b.x,y2:-b.y})) line.setAttribute(key,val);
    svg.append(line);
  }
  const x = num('x'), y = num('y');
  if (x !== null && y !== null && Number.isFinite(x) && Number.isFinite(y)) {
    const point = document.createElementNS(ns, 'circle');
    point.setAttribute('cx', x); point.setAttribute('cy', -y); point.setAttribute('r', 1); point.setAttribute('class', 'point'); svg.append(point);
    const value = $('heading').value === 'custom' ? num('angle') : num('heading');
    if (value !== null && Number.isFinite(value)) {
      const theta = value * Math.PI / 180;
      const arrow = document.createElementNS(ns, 'path'); arrow.setAttribute('class','arrow');
      arrow.setAttribute('d', `M ${x} ${-y} l ${3*Math.cos(theta)} ${-3*Math.sin(theta)}`); svg.append(arrow);
    }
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
    const detail=document.createElement('small'); detail.textContent=p.session+' · '+(data.labels[p.id] ? 'tersimpan' : 'belum diisi'); title.append(detail);
    b.append(img,title); b.addEventListener('click',()=>select(p)); list.append(b);
  }
  const ids = new Set(data.photos.map(p => p.id));
  const saved = Object.keys(data.labels).filter(k => ids.has(k)).length;
  text('progress', `${saved} / ${data.photos.length} foto tersimpan`);
}

function select(photo, checkDirty = true) {
  if (!photo || (checkDirty && dirty && !confirm('Perubahan belum disimpan. Pindah foto?'))) return;
  dirty=false; editRevision++; current=photo; const label=data.labels[photo.id] || {};
  text('photo-name',photo.id.split('/').pop());
  text('photo-meta',`${photo.session} · ${photo.class || 'kelas tidak tersedia'} · ${photo.distance_m == null ? 'jarak tidak tersedia' : 'jarak objek '+photo.distance_m+' m'}`);
  text('photo-state',data.labels[photo.id] ? 'Sudah disimpan' : 'Belum diisi');
  $('photo').src='/api/photo?id='+encodeURIComponent(photo.id);
  const box=$('box'); box.hidden=!Array.isArray(photo.bbox) || photo.bbox.length!==4;
  if (!box.hidden) { const [x,y,w,h]=photo.bbox; Object.assign(box.style,{left:`${x*100}%`,top:`${y*100}%`,width:`${w*100}%`,height:`${h*100}%`}); }
  $('x').value=label.x ?? ''; $('y').value=label.y ?? '';
  const angle=label.heading_degrees;
  $('heading').value=angle == null ? '' : [0,90,180,270].includes(angle) ? String(angle) : 'custom';
  $('angle').value=angle != null && ![0,90,180,270].includes(angle) ? angle : '';
  $('angle-label').hidden=$('heading').value!=='custom';
  $('position-source').value=label.position_source || 'unknown'; $('heading-source').value=label.heading_source || 'unknown'; $('notes').value=label.notes || '';
  text('message', data.labels[photo.id] && (!label.position_source || !label.heading_source) ? 'Label lama: sumber posisi dan arah perlu dikonfirmasi masing-masing.' : '');
  const list=filtered(), index=list.findIndex(p=>p.id===photo.id);
  if (index >= 0) page = Math.floor(index / pageSize);
  text('photo-count',`${index+1} / ${list.length}`); $('previous').disabled=index<=0; $('next').disabled=index<0||index>=list.length-1;
  renderMap(); renderList();
}

async function start() {
  try {
    const res=await fetch('/api/data'); if(!res.ok) throw new Error('Data tidak dapat dimuat'); data=await res.json();
    for (const session of [...new Set(data.photos.map(p=>p.session))]) { const option=document.createElement('option'); option.value=session; option.textContent=session; $('filter').append(option); }
    renderList(); if(data.photos.length) select(data.photos[0]); else text('photo-meta','Tidak ada foto berlabel objek di dataset.');
  } catch (error) { text('progress',error.message); }
}
$('filter').addEventListener('change',()=> {
  if (dirty && !confirm('Perubahan belum disimpan. Pindah sesi?')) { $('filter').value=lastFilter; return; }
  lastFilter=$('filter').value; page=0; const photos=filtered(); if(photos.length) select(photos[0], false); else {current=null; dirty=false; editRevision++; renderList();}
});
$('page-prev').addEventListener('click',()=>{if(page>0){page--;renderList();}});
$('page-next').addEventListener('click',()=>{if((page+1)*pageSize<filtered().length){page++;renderList();}});
$('previous').addEventListener('click',()=>select(filtered()[filtered().findIndex(p=>p.id===current?.id)-1]));
$('next').addEventListener('click',()=>select(filtered()[filtered().findIndex(p=>p.id===current?.id)+1]));
$('pose-form').addEventListener('input',()=>{dirty=true; editRevision++; $('angle-label').hidden=$('heading').value!=='custom'; renderMap();});
$('map').addEventListener('click',event=>{
  const svg=$('map'), point=svg.createSVGPoint(); point.x=event.clientX; point.y=event.clientY;
  const local=point.matrixTransform(svg.getScreenCTM().inverse());
  $('x').value=local.x.toFixed(2); $('y').value=(-local.y).toFixed(2); dirty=true; editRevision++; renderMap();
});
$('pose-form').addEventListener('submit',async event=>{
  event.preventDefault(); if(!current) return;
  const heading=$('heading').value==='custom' ? num('angle') : num('heading');
  const positionSource=$('position-source').value, headingSource=$('heading-source').value;
  const source=positionSource==='measured' && headingSource==='measured' ? 'measured' :
    positionSource==='estimated' || headingSource==='estimated' ? 'estimated' : 'unknown';
  const label={x:num('x'),y:num('y'),heading_degrees:heading,source,position_source:positionSource,heading_source:headingSource,notes:$('notes').value};
  if ((label.x===null)!==(label.y===null)) {text('message','Isi X dan Y bersama, atau kosongkan keduanya.');return;}
  if ($('heading').value==='custom' && (heading===null || heading<0 || heading>=360)) {text('message','Isi arah antara 0 dan kurang dari 360 derajat.');return;}
  if ((label.x===null) !== (positionSource==='unknown') || (heading===null) !== (headingSource==='unknown')) {
    text('message','Pilih sumber terpisah untuk setiap nilai yang diisi; kosongkan nilai yang belum diketahui.');return;
  }
  const savedId=current.id, savedRevision=editRevision;
  $('save').disabled=true;
  try { const response=await fetch('/api/label',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({id:savedId,label})}); const result=await response.json(); if(!response.ok) throw new Error(result.error); data.labels[savedId]=result.label; if(current?.id===savedId) { if(editRevision===savedRevision) {dirty=false; text('message','Label tersimpan.');} else text('message','Versi sebelumnya tersimpan; perubahan baru belum disimpan.'); text('photo-state','Sudah disimpan'); } renderList(); }
  catch(error){if(current?.id===savedId) text('message','Gagal menyimpan: '+error.message); else alert('Gagal menyimpan foto '+savedId+': '+error.message);} finally {$('save').disabled=false;}
});
window.addEventListener('beforeunload', event=>{if(dirty){event.preventDefault(); event.returnValue='';}});
start();
