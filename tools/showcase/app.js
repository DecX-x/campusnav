const $ = id => document.getElementById(id);
const ns = 'http://www.w3.org/2000/svg';
const storageKey = 'campusnav.showcase.rooms.v1';
let map, rooms = [], mode = 'showcase', placing = false, path = [], imageURL = null, uploadRevision = 0;
const say = (id, message) => { $(id).textContent = message; };
const point = id => map.nodes.find(n => n.id === id);
function svg(tag, attrs, parent) {
  const el = document.createElementNS(ns, tag);
  for (const [k, v] of Object.entries(attrs)) el.setAttribute(k, v);
  parent.append(el); return el;
}
function safeRoom(r) {
  return r && typeof r.name === 'string' && r.name.trim().length > 0 && r.name.length <= 80 &&
    ['x','y','width','height'].every(k => typeof r[k] === 'number' && Number.isFinite(r[k])) &&
    r.width >= .01 && r.width <= 200 && r.height >= .01 && r.height <= 200 &&
    r.x >= -5 && r.y >= -6 && r.x + r.width <= 43 && r.y + r.height <= 31;
}
function persist() { localStorage.setItem(storageKey, JSON.stringify(rooms)); }
function draw() {
  const s = $('map'); s.replaceChildren();
  for (const r of rooms) {
    svg('rect', {x:r.x,y:-(r.y+r.height),width:r.width,height:r.height,class:'room-shape'}, s);
    const label = svg('text', {x:r.x+.2,y:-(r.y+r.height)+1,class:'room-label'}, s); label.textContent = r.name;
  }
  for (const segment of map.segments) svg('line', {x1:segment.start.x,y1:-segment.start.y,x2:segment.end.x,y2:-segment.end.y,class:'corridor'}, s);
  for (let i=1; i<path.length; i++) {
    const a=point(path[i-1]), b=point(path[i]);
    svg('line',{x1:a.x,y1:-a.y,x2:b.x,y2:-b.y,class:'route-line'},s);
  }
  for (const n of map.nodes) {
    const c=svg('circle',{cx:n.x,cy:-n.y,r:.35,class:'node'+($('start').value===n.id?' selected':''),tabindex:'0',role:'button','aria-label':`Titik ${n.id}, X ${n.x}, Y ${n.y}`},s);
    const select = e => { if(mode==='showcase'){ e.stopPropagation(); $('start').value=n.id; updateStart(); } };
    c.addEventListener('click',select); c.addEventListener('keydown',e=>{if(e.key==='Enter'||e.key===' '){e.preventDefault();select(e);}});
  }
  const mini=$('minimap');mini.replaceChildren();
  for(const segment of map.segments) svg('line',{x1:segment.start.x,y1:-segment.start.y,x2:segment.end.x,y2:-segment.end.y,class:'corridor'},mini);
  for(let i=1;i<path.length;i++){const a=point(path[i-1]),b=point(path[i]);svg('line',{x1:a.x,y1:-a.y,x2:b.x,y2:-b.y,class:'route-line'},mini);}
  const start=point($('start').value);if(start)svg('circle',{cx:start.x,cy:-start.y,r:1,class:'node selected'},mini);
}
function listRooms() {
  const list=$('room-list'); list.replaceChildren();
  rooms.forEach((r,i)=>{const div=document.createElement('div');div.className='room-item';
    const remove=document.createElement('button');remove.type='button';remove.textContent='Hapus';remove.setAttribute('aria-label','Hapus '+r.name);
    remove.onclick=()=>{if(confirm(`Hapus ${r.name}?`)){rooms.splice(i,1);persist();listRooms();draw();}};
    div.append(remove,document.createTextNode(`${r.name} · ${r.width} × ${r.height} m`));list.append(div);
  });
}
function updateStart() {
  path=[]; const n=point($('start').value);
  $('photo-coord').hidden=!n || !imageURL;
  if(n) say('photo-coord',`Titik manual · X ${n.x} m · Y ${n.y} m`);
  say('route-result','Titik awal manual berubah. Simulasikan ulang rute.'); draw();
}
function shortest(start, end) {
  const dist = Object.fromEntries(map.nodes.map(n=>[n.id,Infinity])), prev={};
  if(!(start in dist) || !(end in dist)) return null;
  const pending=new Set(Object.keys(dist)); dist[start]=0;
  while(pending.size){
    let u=null; for(const id of pending) if(u===null || dist[id]<dist[u]) u=id;
    if(!Number.isFinite(dist[u]) || u===end) break;
    pending.delete(u);
    for(const edge of map.edges){
      let v=null; if(edge.from===u) v=edge.to; else if(edge.bidirectional && edge.to===u) v=edge.from;
      if(!v || !pending.has(v) || !Number.isFinite(edge.distanceM) || edge.distanceM<0) continue;
      const next=dist[u]+edge.distanceM; if(next<dist[v]){dist[v]=next;prev[v]=u;}
    }
  }
  if(!Number.isFinite(dist[end])) return null;
  const route=[end];while(route[0]!==start){if(!prev[route[0]]) return null;route.unshift(prev[route[0]]);}
  return {distance:dist[end],route};
}
function switchMode(next) {
  mode=next; placing=false; $('showcase-controls').hidden=next!=='showcase';$('builder-controls').hidden=next!=='builder';
  $('photo-panel').hidden=next!=='showcase';$('showcase-tab').classList.toggle('active',next==='showcase');$('builder-tab').classList.toggle('active',next==='builder');
  say('map-mode',next==='builder'?'Builder':'Simulasi');say('builder-status','Belum ada penempatan aktif.');draw();
}
$('showcase-tab').onclick=()=>switchMode('showcase');$('builder-tab').onclick=()=>switchMode('builder');
$('start').onchange=updateStart;
$('destination').onchange=()=>{path=[];say('route-result','Tujuan berubah. Simulasikan ulang rute.');draw();};
$('route').onclick=()=>{
  const dest=map.items.find(item=>item.id===$('destination').value && item.type==='room');
  if(!$('start').value || !dest?.waypointNodeId){say('route-result','Pilih titik awal dan tujuan yang punya waypoint.');return;}
  const result=shortest($('start').value,dest.waypointNodeId);
  path=result?.route || [];draw();
  say('route-result',result?`Simulasi ${result.distance.toFixed(1)} m ke ${dest.name}. Waypoint dan denah belum tervalidasi.`:'Tidak ada sambungan rute pada graf draft.');
};
$('room-form').onsubmit=e=>{e.preventDefault();placing=true;say('builder-status','Klik denah untuk meletakkan sudut kiri bawah ruangan.');};
$('map').addEventListener('click',e=>{
  if(mode!=='builder'||!placing)return;
  const p=$('map').createSVGPoint();p.x=e.clientX;p.y=e.clientY;const loc=p.matrixTransform($('map').getScreenCTM().inverse());
  const r={name:$('room-name').value.trim(),x:Math.round(loc.x*100)/100,y:Math.round(-loc.y*100)/100,width:Number($('width').value),height:Number($('height').value),source:'user_input_unverified'};
  if(!safeRoom(r)){say('builder-status','Ruangan harus berada di dalam area denah dan memiliki ukuran valid.');return;}
  rooms.push(r);try{persist();}catch(err){rooms.pop();say('builder-status','Gagal menyimpan di browser: '+err.message);return;}
  placing=false;listRooms();draw();say('builder-status',`${r.name} tersimpan di browser. Posisi dan ukuran belum diverifikasi.`);
});
$('export').onclick=()=>{
  const blob=new Blob([JSON.stringify({schema:'campusnav.showcase.rooms.v1',coordinateSystem:'map x right, y up; meters',rooms},null,2)],{type:'application/json'});
  const a=document.createElement('a');a.href=URL.createObjectURL(blob);a.download='campusnav-ruangan.json';a.click();setTimeout(()=>URL.revokeObjectURL(a.href),1000);
};
$('import').onchange=async e=>{
  const file=e.target.files[0]; if(!file)return;
  try{if(file.size>1_000_000)throw Error('File terlalu besar.');const doc=JSON.parse(await file.text());
    if(doc.schema!=='campusnav.showcase.rooms.v1'||!Array.isArray(doc.rooms)||doc.rooms.length>1000||!doc.rooms.every(safeRoom))throw Error('Format atau ukuran ruangan tidak valid.');
    if(!confirm(`Ganti ${rooms.length} ruangan lokal dengan ${doc.rooms.length} ruangan dari file?`))return;
    const next=doc.rooms.map(r=>({...r,source:'user_input_unverified'}));localStorage.setItem(storageKey,JSON.stringify(next));rooms=next;listRooms();draw();say('builder-status','File diimpor. Data tetap belum diverifikasi.');
  }catch(err){say('builder-status','Gagal mengimpor: '+err.message);}finally{e.target.value='';}
};
$('upload').onchange=async e=>{
  const file=e.target.files[0], revision=++uploadRevision;if(!file)return;
  if(!['image/jpeg','image/png','image/webp'].includes(file.type)||file.size>10*1024*1024){say('match-result','Gunakan JPEG, PNG, atau WebP maksimal 10 MB.');return;}
  if(imageURL)URL.revokeObjectURL(imageURL);imageURL=URL.createObjectURL(file);$('photo').src=imageURL;$('photo').hidden=false;$('minimap').hidden=false;$('photo-placeholder').hidden=true;updateStart();
  say('match-result','Mencari foto referensi…');
  try{const response=await fetch('/api/match',{method:'POST',headers:{'Content-Type':'application/octet-stream'},body:file});const data=await response.json();if(revision!==uploadRevision)return;if(!response.ok)throw Error(data.error);
    const box=$('match-result');box.replaceChildren();const top=data.candidates[0];
    if(!top){box.textContent=`Tidak ada kecocokan di ${data.references} referensi; posisi dan arah foto tidak diketahui.`;return;}
    box.textContent=`Referensi mirip: ${top.folder} · arah referensi ${top.reference_heading}° (${top.heading_source}) · ${top.inliers} inlier. Ini bukan arah atau koordinat foto yang diunggah.`;
    const img=document.createElement('img');img.alt='Foto referensi yang cocok';img.src='/api/photo?id='+encodeURIComponent(top.id);box.append(img);
  }catch(err){if(revision===uploadRevision)say('match-result','Pencocokan gagal: '+err.message);}
};
async function start(){
  try{
    const response=await fetch('/api/map');if(!response.ok)throw Error('Denah tidak dapat dibaca');map=await response.json();
    const raw=localStorage.getItem(storageKey);if(raw){const saved=JSON.parse(raw);if(!Array.isArray(saved)||!saved.every(safeRoom))throw Error('Data ruangan lokal tidak valid; tidak ditimpa.');rooms=saved;}
    for(const n of map.nodes){const o=document.createElement('option');o.value=n.id;o.textContent=`${n.id} · X ${n.x} · Y ${n.y}`;$('start').append(o);}
    for(const item of map.items.filter(i=>i.type==='room')){const o=document.createElement('option');o.value=item.id;o.disabled=!item.waypointNodeId;o.textContent=`${item.name} · ${item.waypointNodeId?'draft':'belum ada waypoint'}`;$('destination').append(o);}
    for(const segment of map.segments){const line=document.createElement('div');line.textContent=`${segment.id} · ${segment.name} — ${segment.lengthM} m`;$('segment-list').append(line);}
    listRooms();draw();
  }catch(err){say('route-result','Gagal memuat: '+err.message);say('builder-status','Gagal memuat: '+err.message);}
}
start();
