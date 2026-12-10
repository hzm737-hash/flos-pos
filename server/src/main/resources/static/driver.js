// Flos – the driver's phone page (/rid/<link>). Says when the driver leaves, delivers and is back, and
// during a trip (only then, and only after the driver agreed) sends the phone's position every 30 s,
// so the restaurant knows when the driver will be back. Czech, with English for drivers who want it.
'use strict';

const TOKEN = location.pathname.split('/').filter(Boolean)[1] || '';
let LANG = 'cs';
try { LANG = localStorage.getItem('flos_driver_lang') === 'en' ? 'en' : 'cs'; } catch (e) { /* storage blocked */ }
const EN = {
  'Načítám…': 'Loading…',
  'Volný': 'Free', 'Čeká na odjezd': 'Ready to leave', 'Rozváží': 'Delivering', 'Vrací se': 'Returning',
  'Odjíždím': 'Leaving', 'Vracím se': 'Returning', 'Jsem zpět': 'I am back', 'Doručeno': 'Delivered',
  'Zpět v restauraci asi': 'Back at the restaurant at about', 'odhad': 'estimate',
  'Žádné objednávky. Až vám pokladna nějakou předá, objeví se tady.': 'No orders. When the till hands you one, it appears here.',
  'Další jízda': 'Next trip', 'Navigovat': 'Navigate', 'Volat': 'Call', 'doručeno': 'delivered',
  'Poloha': 'Location',
  'Během jízdy (od „Odjíždím“ do „Jsem zpět“) tato stránka posílá polohu telefonu restauraci %s, aby věděla, kdy se vrátíte. Mimo jízdu se poloha neposílá. Restaurace vidí jen čas vašeho návratu, ne mapu. Polohy se mažou 24 hodin po jízdě.':
    'During a trip (from “Leaving” to “I am back”) this page sends the phone’s location to %s, so the restaurant knows when you will be back. Outside a trip no location is sent. The restaurant sees only the time of your return, not a map. Locations are deleted 24 hours after the trip.',
  'Rozumím a souhlasím': 'I understand and agree',
  'Během jízdy nechte tuto stránku otevřenou. Když telefon zamknete nebo přepnete do navigace, čas návratu se jen odhaduje.':
    'Keep this page open during the trip. When you lock the phone or switch to navigation, the return time is only estimated.',
  'Poloha je vypnutá. Čas návratu se jen odhaduje. Povolte polohu pro tuto stránku v prohlížeči.': 'Location is off. The return time is only estimated. Allow location for this page in the browser.',
  'Neplatný odkaz řidiče. Požádejte o nový.': 'Invalid driver link. Ask for a new one.',
  'Bez připojení, zkouším znovu…': 'Offline, trying again…',
  'Hotově': 'Cash', 'Zákazník': 'Customer', 'Pozn.': 'Note',
};
const t = (s, ...a) => { let r = (LANG === 'en' && EN[s]) || s; a.forEach((x) => { r = r.replace('%s', x); }); return r; };
const esc = (v) => String(v ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const kc = (h) => (Number(h || 0) / 100).toLocaleString('cs-CZ', { maximumFractionDigits: 2 }) + ' Kč';
const STATUS = { FREE: 'Volný', READY: 'Čeká na odjezd', OUT: 'Rozváží', RETURNING: 'Vrací se' };

let page = null;
let error = '';
let busy = false;
let last = null;      // the newest position from the phone
let sentAt = 0;       // when a position was last sent
let watch = null;
let wakeLock = null;
let gpsDenied = false;

async function call(path, body) {
  const res = await fetch('/rid-api/' + encodeURIComponent(TOKEN) + path, {
    method: body === undefined ? 'GET' : 'POST',
    headers: body === undefined ? {} : { 'Content-Type': 'application/json' },
    body: body === undefined ? undefined : JSON.stringify(body),
    cache: 'no-store',
  });
  const text = await res.text();
  const data = text ? JSON.parse(text) : null;
  if (!res.ok) throw new Error((data && data.error) || ('HTTP ' + res.status));
  return data;
}

/** A fresh position for a tap (5 s at most), else the newest one, else none. */
function position() {
  return new Promise((resolve) => {
    if (!page || !page.consent || !navigator.geolocation) return resolve(null);
    const done = (p) => resolve(p);
    navigator.geolocation.getCurrentPosition(
      (p) => { last = p; gpsDenied = false; done(p); },
      (e) => { if (e.code === 1) gpsDenied = true; done(last); },
      { enableHighAccuracy: true, timeout: 5000, maximumAge: 30000 },
    );
  });
}
const tap = (p) => (p ? { lat: p.coords.latitude, lon: p.coords.longitude, accuracy: p.coords.accuracy } : {});

async function act(path, withPosition) {
  if (busy) return;
  busy = true; render();
  try {
    const p = withPosition ? await position() : null;
    page = await call(path, tap(p));
    if (p) sentAt = Date.now();
    error = '';
  } catch (e) { error = e.message; }
  busy = false;
  track(); render();
}

async function refresh() {
  try { page = await call(''); error = ''; } catch (e) { error = e.message === 'Failed to fetch' ? t('Bez připojení, zkouším znovu…') : e.message; }
  track(); render();
}

/** Watches the position and keeps the screen on, only during a trip. */
function track() {
  const on = page && page.tracking;
  if (on && watch === null && navigator.geolocation) {
    watch = navigator.geolocation.watchPosition(
      (p) => { last = p; gpsDenied = false; },
      (e) => { if (e.code === 1) { gpsDenied = true; render(); } },
      { enableHighAccuracy: true, maximumAge: 15000, timeout: 30000 },
    );
    keepAwake();
  } else if (!on && watch !== null) {
    navigator.geolocation.clearWatch(watch); watch = null; last = null;
    if (wakeLock) { wakeLock.release().catch(() => {}); wakeLock = null; }
  }
}

async function keepAwake() {
  try { if ('wakeLock' in navigator && !wakeLock && document.visibilityState === 'visible') { wakeLock = await navigator.wakeLock.request('screen'); wakeLock.addEventListener('release', () => { wakeLock = null; }); } } catch (e) { /* not allowed */ }
}

/** Every 30 s during a trip: the newest position, if there is a new one. */
async function sendPosition() {
  if (!page || !page.tracking || !last || busy) return;
  if (last.timestamp <= sentAt) return;
  const p = last;
  try { page = await call('/position', { lat: p.coords.latitude, lon: p.coords.longitude, accuracy: p.coords.accuracy }); sentAt = p.timestamp; error = ''; track(); render(); } catch (e) { /* next time */ }
}

function clock(ms) { return new Date(ms).toLocaleTimeString(LANG === 'en' ? 'en-GB' : 'cs-CZ', { hour: '2-digit', minute: '2-digit' }); }

function orderCard(o, inTrip, onTrip) {
  const delivered = o.deliveredAt != null;
  const nav = 'https://www.google.com/maps/dir/?api=1&travelmode=driving&destination=' + encodeURIComponent(o.address);
  const tel = (o.phone || '').replace(/[^\d+]/g, '');
  return `<div class="card ${delivered ? 'done' : ''} ${onTrip && !inTrip ? 'next' : ''}">
    <h2>${esc(o.ref)}${o.amount ? ' · ' + kc(o.amount) : ''}${o.payment ? ' · ' + esc(t(o.payment)) : ''}</h2>
    <div>${esc(o.address)}</div>
    ${o.customer ? `<div class="muted">${esc(o.customer)}${o.phone ? ' · ' + esc(o.phone) : ''}</div>` : ''}
    ${o.label ? `<div class="muted">${esc(o.label)}</div>` : ''}
    ${o.note ? `<div class="muted">${t('Pozn.')} ${esc(o.note)}</div>` : ''}
    ${onTrip && !inTrip ? `<div class="muted"><b>${t('Další jízda')}</b></div>` : ''}
    ${delivered ? `<div class="muted">✓ ${t('doručeno')} ${clock(o.deliveredAt)}</div>` : `<div class="row">
      <a class="btn ghost small" href="${nav}" target="_blank" rel="noopener">${t('Navigovat')}</a>
      ${tel ? `<a class="btn ghost small" href="tel:${esc(tel)}">${t('Volat')}</a>` : ''}
      ${inTrip ? `<button class="green small" data-deliver="${o.id}" ${busy ? 'disabled' : ''}>${t('Doručeno')}</button>` : ''}</div>`}
  </div>`;
}

function render() {
  const main = document.getElementById('main');
  const langBtn = `<button class="lang" id="lang">${LANG === 'en' ? 'Čeština' : 'English'}</button>`;
  if (!page) { main.innerHTML = `<p class="${error ? 'error' : 'muted'}">${esc(error ? t(error) : t('Načítám…'))}</p>` + langBtn; bindLang(); return; }
  const p = page;
  if (!p.consent) {
    main.innerHTML = `<header><h1>${esc(p.name)}</h1></header><p class="muted">${esc(p.business)}</p>
      <div class="notice"><b>📍 ${t('Poloha')}</b><br>${esc(t('Během jízdy (od „Odjíždím“ do „Jsem zpět“) tato stránka posílá polohu telefonu restauraci %s, aby věděla, kdy se vrátíte. Mimo jízdu se poloha neposílá. Restaurace vidí jen čas vašeho návratu, ne mapu. Polohy se mažou 24 hodin po jízdě.', p.business))}</div>
      <p><button id="consent">${t('Rozumím a souhlasím')}</button></p>${error ? `<p class="error">${esc(t(error))}</p>` : ''}` + langBtn;
    bindLang();
    document.getElementById('consent').onclick = () => act('/consent', false);
    return;
  }
  const inTrip = p.status === 'OUT' || p.status === 'RETURNING';
  // Orders taken on this trip; the rest (handed over meanwhile) wait for the next one.
  const cards = p.orders.map((o) => orderCard(o, inTrip && o.inTrip, inTrip)).join('');
  let action = '';
  if (p.status === 'FREE' || p.status === 'READY') action = `<button id="leave" ${busy || !p.orders.length ? 'disabled' : ''}>${t('Odjíždím')}</button>`;
  else if (p.status === 'OUT') action = `<button id="returning" ${busy ? 'disabled' : ''}>${t('Vracím se')}</button>`;
  else if (p.status === 'RETURNING') action = `<button id="back" class="green" ${busy ? 'disabled' : ''}>${t('Jsem zpět')}</button>`;
  main.innerHTML = `<header><h1>${esc(p.name)}</h1><span class="chip ${esc(p.status)}">${t(STATUS[p.status] || p.status)}</span></header>
    <p class="muted">${esc(p.business)}</p>
    ${inTrip && p.etaAt ? `<div class="eta"><span>${t('Zpět v restauraci asi')}${p.estimate ? ' (' + t('odhad') + ')' : ''}</span><b>${clock(p.etaAt)}</b></div>` : ''}
    ${cards || `<p class="muted">${t('Žádné objednávky. Až vám pokladna nějakou předá, objeví se tady.')}</p>`}
    <p>${action}</p>
    ${error ? `<p class="error">${esc(t(error))}</p>` : ''}
    ${inTrip && gpsDenied ? `<div class="notice warn">${t('Poloha je vypnutá. Čas návratu se jen odhaduje. Povolte polohu pro tuto stránku v prohlížeči.')}</div>` : ''}
    ${inTrip ? `<div class="notice">📍 ${t('Během jízdy nechte tuto stránku otevřenou. Když telefon zamknete nebo přepnete do navigace, čas návratu se jen odhaduje.')}</div>` : ''}` + langBtn;
  bindLang();
  const on = (id, fn) => { const b = document.getElementById(id); if (b) b.onclick = fn; };
  on('leave', () => act('/leave', true));
  on('returning', () => act('/returning', true));
  on('back', () => act('/back', false));
  main.querySelectorAll('[data-deliver]').forEach((b) => (b.onclick = () => act('/delivered/' + b.dataset.deliver, true)));
}

function bindLang() {
  const b = document.getElementById('lang');
  if (b) b.onclick = () => { LANG = LANG === 'en' ? 'cs' : 'en'; try { localStorage.setItem('flos_driver_lang', LANG); } catch (e) { /* */ } document.documentElement.lang = LANG; render(); };
}

document.documentElement.lang = LANG;
document.addEventListener('visibilitychange', () => { if (document.visibilityState === 'visible') { refresh(); if (page && page.tracking) keepAwake(); } });
setInterval(sendPosition, 30000);
setInterval(() => { if (!busy) refresh(); }, 20000);
refresh();
