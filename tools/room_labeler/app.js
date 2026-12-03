'use strict';
const $ = id => document.getElementById(id);
const storageKey = 'campusnav.room-labels.v1';
const headings = {'0':'→ Kanan denah','90':'↑ Atas denah','180':'← Kiri denah','270':'↓ Bawah denah'};
const sides = {left:'Kiri', right:'Kanan', front:'Depan', unknown:'Belum tahu'};
let map, rooms = [], selected = null, labels = {}, storageBlocked = false;
const key = (room, heading) => `${room}|${heading}`;

function validate(data) {
  if (!data || data.schema !== 'campusnav.room-side-labels.v1' || data.map !== map.name || data.reference_layout_version !== map.reference_layout_version || !Array.isArray(data.labels)) throw Error('Format atau denah tidak cocok.');
  const result = {};
  for (const label of data.labels) {
    if (!label || !rooms.some(r => r.id === label.room_id) || !Object.hasOwn(headings, String(label.approach_heading_degrees)) || !Object.hasOwn(sides, label.door_side) || typeof label.notes !== 'string' || label.notes.length > 500) throw Error('Ada label yang tidak valid; data lama tidak diubah.');
    const id = key(label.room_id, label.approach_heading_degrees);
    if (result[id]) throw Error('Ada label ganda untuk ruangan dan arah yang sama.');
    result[id] = {room_id:label.room_id, approach_heading_degrees:label.approach_heading_degrees, door_side:label.door_side, notes:label.notes};
  }
  return result;
}
function documentData() { return {schema:'campusnav.room-side-labels.v1',map:map.name,reference_layout_version:map.reference_layout_version,coordinate_system:'map x right, y up; heading 0 right, 90 up, 180 left, 270 down',labels:Object.values(labels)}; }
function persist(next) {
  if (storageBlocked) throw Error('Data lama tidak dikenali. Salin data browser sebelum mengubahnya.');
  const previous = labels; labels = next;
  try { localStorage.setItem(storageKey, JSON.stringify(documentData())); }
  catch (e) { labels = previous; throw Error('Penyimpanan browser gagal; label lama tidak diubah.'); }
}
function el(tag, text, cls) { const n = document.createElement(tag); n.textContent = text; if (cls) n.className = cls; return n; }
function selectedHeading() { return document.querySelector('input[name="heading"]:checked')?.value; }
function choose(id) { selected = id; render(); loadForm(); }
function loadForm() {
  const heading = selectedHeading();
  document.querySelectorAll('input[name="side"]').forEach(input => input.checked = false);
  $('notes').value = '';
  const item = labels[key(selected, heading)];
  if (item) { document.querySelector(`input[name="side"][value="${item.door_side}"]`).checked = true; $('notes').value = item.notes; }
}
function render() {
  $('rooms').replaceChildren();
  for (const room of rooms) {
    const b = el('button', room.name, 'room' + (selected === room.id ? ' active' : ''));
    b.type = 'button'; b.addEventListener('click', () => choose(room.id)); $('rooms').append(b);
  }
  const current = rooms.find(room => room.id === selected);
  $('room-title').textContent = current?.name || 'Pilih ruangan';
  $('room-meta').textContent = current ? current.position ? `Koordinat denah: (${current.position.x}, ${current.position.y}) m` : 'Koordinat ruangan belum tersedia.' : 'Belum ada ruangan dipilih.';
  $('save').disabled = !current || storageBlocked; $('remove').disabled = !current || storageBlocked;
  const svg = $('map'); svg.replaceChildren();
  const nodes = Object.fromEntries(map.nodes.map(node => [node.id,node]));
  const ns = 'http://www.w3.org/2000/svg';
  for (const edge of map.edges) {
    const a=nodes[edge.from], b=nodes[edge.to]; if (!a || !b) continue;
    const line=document.createElementNS(ns,'line'); for (const [k,v] of Object.entries({x1:a.x,y1:-a.y,x2:b.x,y2:-b.y})) line.setAttribute(k,v);
    line.setAttribute('class','edge'); svg.append(line);
  }
  for (const room of rooms) {
    if (!room.position || !Number.isFinite(room.position.x) || !Number.isFinite(room.position.y)) continue;
    const circle=document.createElementNS(ns,'circle'); circle.setAttribute('cx',room.position.x);circle.setAttribute('cy',-room.position.y);circle.setAttribute('r',.8); circle.setAttribute('class','marker' + (selected === room.id ? ' active' : '')); circle.setAttribute('tabindex','0'); circle.setAttribute('role','button');circle.setAttribute('aria-label',room.name); circle.addEventListener('click',()=>choose(room.id)); circle.addEventListener('keydown',e=>{if(e.key==='Enter'||e.key===' '){e.preventDefault();choose(room.id);}}); svg.append(circle);
    const title=document.createElementNS(ns,'title'); title.textContent=room.name; circle.append(title);
  }
  $('labels').replaceChildren();
  for (const label of Object.values(labels)) {
    const row=el('div','','label-row'); row.append(el('strong', rooms.find(r=>r.id===label.room_id)?.name || label.room_id),el('span',`${headings[label.approach_heading_degrees]} · Pintu ${sides[label.door_side]}`));
    if(label.notes)row.append(el('span',label.notes)); $('labels').append(row);
  }
  if (!Object.keys(labels).length) $('labels').append(el('p','Belum ada label tersimpan.'));
  $('progress').textContent=`${Object.keys(labels).length} label tersimpan`;
}
document.querySelectorAll('input[name="heading"]').forEach(input=>input.addEventListener('change',loadForm));
$('form').addEventListener('submit',e=>{
  e.preventDefault(); const heading=selectedHeading(), side=document.querySelector('input[name="side"]:checked')?.value;
  if(!selected || heading===undefined || !side)return;
  try { persist({...labels,[key(selected,heading)]:{room_id:selected,approach_heading_degrees:Number(heading),door_side:side,notes:$('notes').value.trim()}}); render(); $('status').textContent='Label disimpan di browser ini. Unduh JSON untuk cadangan.'; }
  catch(error){$('status').textContent=error.message;}
});
$('remove').addEventListener('click',()=>{const heading=selectedHeading();if(!selected||heading===undefined)return; const next={...labels};delete next[key(selected,heading)];try{persist(next);render();loadForm();$('status').textContent='Label pilihan ini dihapus.';}catch(e){$('status').textContent=e.message;}});
$('export').addEventListener('click',()=>{const blob=new Blob([JSON.stringify(documentData(),null,2)],{type:'application/json'});const url=URL.createObjectURL(blob);const a=document.createElement('a');a.href=url;a.download='campusnav-label-pintu.json';a.click();setTimeout(()=>URL.revokeObjectURL(url),1000);});
$('import').addEventListener('change',async event=>{const file=event.target.files[0];if(!file)return;try{const imported=validate(JSON.parse(await file.text()));if(Object.keys(labels).length && !confirm('Ganti semua label di browser dengan isi file ini?'))return;persist(imported);render();loadForm();$('status').textContent='Cadangan berhasil dimuat.';}catch(e){$('status').textContent=`Gagal memuat: ${e.message}`;}finally{event.target.value='';}});
fetch('/map.json').then(r=>{if(!r.ok)throw Error('Denah tidak tersedia');return r.json();}).then(data=>{map=data;rooms=map.items.filter(item=>item.type==='room');const saved=localStorage.getItem(storageKey);if(saved){try{labels=validate(JSON.parse(saved));}catch(e){storageBlocked=true;$('status').textContent='Data browser tidak dikenali; penyimpanan dinonaktifkan agar data lama tidak tertimpa.';}}render();}).catch(e=>{$('progress').textContent=e.message;$('save').disabled=true;});
