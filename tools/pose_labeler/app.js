const $ = id => document.getElementById(id);
let data, current = null, dirty = false, lastFilter = '';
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
  if (!photos.length) { const el = document.createElement('p'); el.className='empty'; el.textContent='Tidak ada foto pada sesi ini.'; list.append(el); }
  for (const p of photos) {
    const b = document.createElement('button'); b.type='button'; b.className='photo-row' + (p.id === current?.id ? ' active' : '');
    const img=document.createElement('img'); img.src='/api/photo?id='+encodeURIComponent(p.id); img.alt=''; img.loading='lazy';
    const title=document.createElement('span'); title.textContent=p.id.split('/').pop();
    const detail=document.createElement('small'); detail.textContent=p.session+' · '+(data.labels[p.id] ? 'tersimpan' : 'belum diisi'); title.append(detail);
    b.append(img,title); b.addEventListener('click',()=>select(p)); list.append(b);
  }
  const saved = Object.keys(data.labels).filter(k => data.photos.some(p => p.id === k)).length;
  text('progress', `${saved} / ${data.photos.length} foto tersimpan`);
}

function select(photo, checkDirty = true) {
  if (!photo || (checkDirty && dirty && !confirm('Perubahan belum disimpan. Pindah foto?'))) return;
  dirty=false; current=photo; const label=data.labels[photo.id] || {};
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
  $('source').value=label.source || 'unknown'; $('notes').value=label.notes || '';
  text('message','');
  const list=filtered(), index=list.findIndex(p=>p.id===photo.id);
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
  lastFilter=$('filter').value; const photos=filtered(); if(photos.length) select(photos[0], false); else {current=null; dirty=false; renderList();}
});
$('previous').addEventListener('click',()=>select(filtered()[filtered().findIndex(p=>p.id===current?.id)-1]));
$('next').addEventListener('click',()=>select(filtered()[filtered().findIndex(p=>p.id===current?.id)+1]));
$('pose-form').addEventListener('input',()=>{dirty=true; $('angle-label').hidden=$('heading').value!=='custom'; renderMap();});
$('map').addEventListener('click',event=>{
  const svg=$('map'), point=svg.createSVGPoint(); point.x=event.clientX; point.y=event.clientY;
  const local=point.matrixTransform(svg.getScreenCTM().inverse());
  $('x').value=local.x.toFixed(2); $('y').value=(-local.y).toFixed(2); dirty=true; renderMap();
});
$('pose-form').addEventListener('submit',async event=>{
  event.preventDefault(); if(!current) return;
  const heading=$('heading').value==='custom' ? num('angle') : num('heading');
  const label={x:num('x'),y:num('y'),heading_degrees:heading,source:$('source').value,notes:$('notes').value};
  if ((label.x===null)!==(label.y===null)) {text('message','Isi X dan Y bersama, atau kosongkan keduanya.');return;}
  if ($('heading').value==='custom' && (heading===null || heading<0 || heading>=360)) {text('message','Isi arah antara 0 dan kurang dari 360 derajat.');return;}
  $('save').disabled=true;
  try { const response=await fetch('/api/label',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({id:current.id,label})}); const result=await response.json(); if(!response.ok) throw new Error(result.error); data.labels[current.id]=result.label; dirty=false; text('message','Label tersimpan.'); text('photo-state','Sudah disimpan'); renderList(); }
  catch(error){text('message','Gagal menyimpan: '+error.message);} finally {$('save').disabled=false;}
});
window.addEventListener('beforeunload', event=>{if(dirty){event.preventDefault(); event.returnValue='';}});
start();
