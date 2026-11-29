// Imágenes: la base guarda claves de R2, no direcciones (nota del vault «Imágenes - criterio único»).
// Correr DESPUÉS de desplegar el DriveManager que lee las dos formas (feat/imagenes-publicas).
//
// Qué hace:
//   1. drive_cards.render_key ← cards.renderKey de su carta (filas web-<id> y las de Drive con render_of).
//   2. edition_metadata.edition_image: dirección del bucket o /api/drive/editions/image/<f> → clave editions/<f>.
//   3. cards.altArts[].url y cards.altImage: dirección del bucket → clave (cards-alt/…).
//   4. deck_lists.deck_image y homeContent.decks[].deck_image → imagen actual de su carta (la que dibuja el editor).
//      homeContent.edition.edition_image → clave, como en 2.
//   5. Verificación: lo que queda sin migrar y las direcciones a comprobar (líneas CHECK).
//
// Uso (DRY_RUN=1 por defecto: solo lista; con DRY_RUN=0 respalda y escribe):
//   mongosh "$URI" --quiet --eval 'var BASE="https://pub-….r2.dev"; var DRY_RUN=1' 2026-11-29-imagenes-claves.js
// BASE es R2_PUBLIC_URL (la misma de drive.env / SSM). Respaldo: colecciones backup_<fecha>_imagenes_<colección>.
// Comprobar después que cada dirección responde 200:
//   … | grep '^CHECK ' | cut -d' ' -f2 | xargs -n1 curl -s -o /dev/null -w '%{http_code} %{url_effective}\n' | grep -v '^200'
if (typeof BASE === 'undefined' || !/^https?:\/\//.test(BASE)) throw new Error('Falta BASE (R2_PUBLIC_URL)');
const base = BASE.trim().replace(/\/+$/, '');
const dry = typeof DRY_RUN === 'undefined' ? true : !!DRY_RUN;
const LEGACY_EDITION = '/api/drive/editions/image/';
const stamp = new Date().toISOString().slice(0, 10).replace(/-/g, '_');

/** La clave de una dirección del bucket (sin ?v=) o del camino viejo de portadas; lo demás, igual. */
function keyOf(v) {
  if (!v || typeof v !== 'string') return v;
  if (v.startsWith(LEGACY_EDITION)) return 'editions/' + v.slice(LEGACY_EDITION.length).split('?')[0];
  if (v.startsWith(base + '/')) return v.slice(base.length + 1).split('?')[0];
  return v;
}
const urlOf = (key) => (key && !/^(https?:|data:|blob:|\/)/.test(key) ? base + '/' + key : key);

// ── Respaldo ────────────────────────────────────────────────────────────────
const COLLECTIONS = ['drive_cards', 'edition_metadata', 'cards', 'deck_lists', 'homeContent'];
if (!dry) {
  for (const c of COLLECTIONS) {
    const name = `backup_${stamp}_imagenes_${c}`;
    if (db.getCollectionNames().includes(name)) throw new Error(`Ya existe ${name}: ¿se corrió hoy? Revisar antes de seguir`);
    db.getCollection(c).aggregate([{ $match: {} }, { $out: name }]);
    print(`BACKUP ${c} → ${name} (${db.getCollection(name).countDocuments()} documentos)`);
  }
}

// ── 1. drive_cards.render_key ───────────────────────────────────────────────
const renders = new Map();
db.cards.find({ renderKey: { $type: 'string' } }, { renderKey: 1 }).forEach((c) => renders.set(String(c._id), c.renderKey));
const driveOps = [];
const driveRows = new Map();
let withoutRender = 0;
db.drive_cards.find().forEach((d) => {
  const cardId = d.source === 'web' ? String(d._id).replace(/^web-/, '') : d.render_of;
  const key = cardId ? renders.get(String(cardId)) : null;
  driveRows.set(String(d._id), { ...d, render_key: key || d.render_key });
  if (!cardId) return;
  if (!key) { withoutRender++; return; }
  if (d.render_key !== key) driveOps.push({ updateOne: { filter: { _id: d._id }, update: { $set: { render_key: key } } } });
});
print(`1. drive_cards: ${driveOps.length} con render_key nuevo; ${withoutRender} con carta pero sin render (quedan con la ruta de la API)`);
if (!dry && driveOps.length) print(`   modificados: ${db.drive_cards.bulkWrite(driveOps).modifiedCount}`);

// ── 2. edition_metadata.edition_image ───────────────────────────────────────
const editionOps = [];
db.edition_metadata.find({ edition_image: { $type: 'string' } }).forEach((e) => {
  const key = keyOf(e.edition_image);
  if (key === e.edition_image) return;
  print(`   ${e._id}: ${e.edition_image} → ${key}`);
  editionOps.push({ updateOne: { filter: { _id: e._id }, update: { $set: { edition_image: key } } } });
});
print(`2. edition_metadata: ${editionOps.length} portadas a clave`);
if (!dry && editionOps.length) print(`   modificados: ${db.edition_metadata.bulkWrite(editionOps).modifiedCount}`);

// ── 3. cards.altArts[].url y cards.altImage ─────────────────────────────────
const altOps = [];
db.cards.find({ $or: [{ 'altArts.0': { $exists: true } }, { altImage: { $type: 'string' } }] }, { altArts: 1, altImage: 1 }).forEach((c) => {
  const set = {};
  if (Array.isArray(c.altArts)) {
    const arts = c.altArts.map((a) => ({ ...a, url: keyOf(a.url) }));
    if (arts.some((a, i) => a.url !== c.altArts[i].url)) set.altArts = arts;
  }
  if (typeof c.altImage === 'string' && keyOf(c.altImage) !== c.altImage) set.altImage = keyOf(c.altImage);
  if (Object.keys(set).length) {
    print(`   ${c._id}: ${JSON.stringify(set)}`);
    altOps.push({ updateOne: { filter: { _id: c._id }, update: { $set: set } } });
  }
});
print(`3. cards: ${altOps.length} con artes alternativos a clave`);
if (!dry && altOps.length) print(`   modificados: ${db.cards.bulkWrite(altOps).modifiedCount}`);

// ── 4. Portadas de mazo (lo mismo que DeckCovers al leer) ──────────────────
const byRenderOf = new Map();
for (const d of driveRows.values()) if (d.render_of && !byRenderOf.has(String(d.render_of))) byRenderOf.set(String(d.render_of), d);
function currentCover(cover) {
  if (!cover || typeof cover !== 'string') return cover;
  let m = /(?:\/api\/cards\/|(?:^|\/)card-render\/)([A-Za-z0-9_-]+)(?:\/|$)/.exec(cover);
  let row = null;
  if (m) row = driveRows.get('web-' + m[1]) || byRenderOf.get(m[1]);
  else if ((m = /(?:^|\/)cards\/([A-Za-z0-9_-]+)\.jpe?g(?:[?#]|$)/.exec(cover))) row = driveRows.get(m[1]);
  if (!row) return cover;
  return row.render_key ? base + '/' + row.render_key : cover;
}
const deckOps = [];
let deckMissing = 0;
db.deck_lists.find({ deck_image: { $type: 'string' } }, { deck_image: 1 }).forEach((d) => {
  const now = currentCover(d.deck_image);
  if (now === d.deck_image) { if (/\/cards\/|\/api\/cards\//.test(d.deck_image)) deckMissing++; return; }
  deckOps.push({ updateOne: { filter: { _id: d._id }, update: { $set: { deck_image: now } } } });
});
print(`4. deck_lists: ${deckOps.length} portadas a la imagen actual; ${deckMissing} apuntan a una carta que ya no está (se dejan)`);
if (!dry && deckOps.length) print(`   modificados: ${db.deck_lists.bulkWrite(deckOps).modifiedCount}`);

let homeChanges = 0;
db.homeContent.find().forEach((h) => {
  const set = {};
  if (Array.isArray(h.decks)) {
    const decks = h.decks.map((d) => (d && typeof d.deck_image === 'string' ? { ...d, deck_image: currentCover(d.deck_image) } : d));
    if (decks.some((d, i) => d && h.decks[i] && d.deck_image !== h.decks[i].deck_image)) set.decks = decks;
  }
  if (h.edition && typeof h.edition.edition_image === 'string' && keyOf(h.edition.edition_image) !== h.edition.edition_image) {
    set['edition.edition_image'] = keyOf(h.edition.edition_image);
  }
  if (!Object.keys(set).length) return;
  homeChanges++;
  print(`   homeContent ${h._id}: ${Object.keys(set).join(', ')}`);
  if (!dry) db.homeContent.updateOne({ _id: h._id }, { $set: set });
});
print(`   homeContent: ${homeChanges} documento(s) a actualizar`);

// ── 5. Verificación ─────────────────────────────────────────────────────────
if (!dry) {
  const left = {
    'edition_metadata (dirección del bucket o API)': db.edition_metadata.countDocuments({ edition_image: { $regex: '^(' + base.replace(/[.*+?^${}()|[\]\\]/g, '\\$&') + '/|/api/)' } }),
    'cards.altArts con dirección del bucket': db.cards.countDocuments({ 'altArts.url': { $regex: '^' + base.replace(/[.*+?^${}()|[\]\\]/g, '\\$&') + '/' } }),
    'drive_cards con carta y sin render_key': db.drive_cards.countDocuments({ $or: [{ source: 'web' }, { render_of: { $ne: null } }], render_key: null }),
  };
  print('5. Quedan sin migrar: ' + JSON.stringify(left));
}
// Direcciones a comprobar (200): portadas, artes alternativos y una muestra de cartas terminadas
db.edition_metadata.find({ edition_image: { $type: 'string' } }).forEach((e) => print('CHECK ' + urlOf(dry ? keyOf(e.edition_image) : e.edition_image)));
db.cards.find({ 'altArts.0': { $exists: true } }, { altArts: 1 }).forEach((c) => c.altArts.forEach((a) => print('CHECK ' + urlOf(dry ? keyOf(a.url) : a.url))));
[...renders.values()].slice(0, 20).forEach((k) => print('CHECK ' + urlOf(k)));
print(dry ? 'DRY_RUN: no se escribió nada.' : 'Listo.');
