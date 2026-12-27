// Multiplayer Card Games: keeps the game on the device for players who added it to a home screen (MIT).
// docs/adr/0005 explains the design. Never delete this file from the site: devices that keep a copy ask
// for it at every start, and a new one is how they get every update, the last one included.
'use strict';

// The build puts this release's files here, each path with its SHA-256 (writeOfflineManifest in web/build.gradle.kts).
const RELEASE = { version: 'unbuilt', files: {} };

const PREFIX = 'mcg-site-';
const SITE_CACHE = PREFIX + RELEASE.version;
const FONT_CACHE = 'mcg-fonts';
const FONT_ORIGIN = 'https://fonts.gstatic.com';
const MAX_FONTS = 600;
const HASH_HEADER = 'X-MCG-SHA256';
const LANGUAGE_FILE = /^catalog\/i18n\/(?:\w+\/)?(\w+)\.json$/;

const isLanguage = (path) => LANGUAGE_FILE.test(path) && LANGUAGE_FILE.exec(path)[1] !== 'en';

/** The files every copy has. Languages join them once they're used, and the download page stays online. */
const isCore = (path) => !isLanguage(path) && !path.startsWith('download/') && path !== 'sw.js';

const listed = (path) => Object.hasOwn(RELEASE.files, path);

/** The address a file is kept under. */
const addressOf = (path) => new URL(path, registration.scope).href;

/** The site's file that answers [url], or null for one that isn't part of this release. */
function fileFor(url) {
  const scope = new URL(registration.scope);
  if (url.origin !== scope.origin || !url.pathname.startsWith(scope.pathname)) return null;
  let path = url.pathname.slice(scope.pathname.length);
  if (path === '' || path.endsWith('/')) path += 'index.html';
  return listed(path) && (isCore(path) || isLanguage(path)) ? path : null;
}

/** The site no longer has the file that this release needs. */
class WrongRelease extends Error {}

/** Downloads [path] and checks that it belongs to this release. */
async function download(path) {
  const response = await fetch(addressOf(path), { cache: 'no-cache' });
  if (response.status === 404) throw new WrongRelease(`${path} is gone`);
  if (!response.ok) throw new Error(`${path}: HTTP ${response.status}`);
  const body = await response.arrayBuffer();
  const digest = new Uint8Array(await crypto.subtle.digest('SHA-256', body));
  const hash = Array.from(digest, (byte) => byte.toString(16).padStart(2, '0')).join('');
  if (hash !== RELEASE.files[path]) throw new WrongRelease(`${path} is from another release`);
  return new Response(body, {
    headers: { 'Content-Type': response.headers.get('Content-Type') || 'application/octet-stream', [HASH_HEADER]: hash },
  });
}

/** Keeps [path] in [cache]: from an older copy where the file hasn't changed, or else from the site. */
async function keep(path, cache, older) {
  const address = addressOf(path);
  if (await cache.match(address)) return;
  for (const copy of older) {
    const same = await copy.match(address);
    if (same && same.headers.get(HASH_HEADER) === RELEASE.files[path]) return cache.put(address, same);
  }
  await cache.put(address, await download(path));
}

/**
 * Collects the whole release in a cache of its own while the copy in use stays as it is. Any file that is
 * missing, cut off or from another release fails the install: the browser then keeps the old copy and
 * tries again at a later start, with the files that did arrive already in place.
 */
async function install() {
  const older = await Promise.all((await caches.keys()).filter((name) => name.startsWith(PREFIX) && name !== SITE_CACHE).map((name) => caches.open(name)));
  const languages = new Set();
  for (const copy of older) {
    for (const request of await copy.keys()) {
      const path = fileFor(new URL(request.url));
      if (path && isLanguage(path)) languages.add(path);
    }
  }
  const wanted = [...Object.keys(RELEASE.files).filter(isCore), ...languages];
  if (!wanted.includes('index.html')) throw new Error('This build has no list of files');
  // A second round from scratch, for when the first one's cache lost files: an older copy that was just
  // starting cleaned it away, or Safari's private windows can't read back what a broken-off install left there.
  for (let round = 1; round <= 2; round++) {
    const cache = await caches.open(SITE_CACHE);
    const queue = [...wanted];
    await Promise.all(Array.from({ length: 4 }, async () => {
      for (let path = queue.shift(); path; path = queue.shift()) await keep(path, cache, older);
    }));
    const kept = await caches.open(SITE_CACHE); // by name again, as the page will
    let complete = true;
    for (const path of wanted) complete = complete && !!await kept.match(addressOf(path)); // one by one: they are large
    if (complete) return;
    await caches.delete(SITE_CACHE);
  }
  throw new Error("This browser doesn't keep the files");
}

async function activate() {
  // Leave the caches alone while a newer release is filling its own.
  if (!registration.installing) {
    for (const name of await caches.keys()) if (name.startsWith(PREFIX) && name !== SITE_CACHE) await caches.delete(name);
  }
  const fonts = await caches.open(FONT_CACHE);
  const kept = await fonts.keys();
  for (const request of kept.slice(0, Math.max(0, kept.length - MAX_FONTS))) await fonts.delete(request);
  await clients.claim();
}

/** Answers with this release's file only, so a page never mixes two releases. */
async function serve(path, request) {
  // Without a copy (see below, or cleared by the browser) the site answers as if this file didn't exist.
  if (!await caches.has(SITE_CACHE)) return fetch(request);
  const cache = await caches.open(SITE_CACHE);
  const kept = await cache.match(addressOf(path));
  if (kept) return kept;
  try {
    const response = await download(path);
    await cache.put(addressOf(path), response.clone()).catch(() => {});
    return response;
  } catch (error) {
    // A language of a newer release still reads well in this one, but isn't kept with it.
    if (isLanguage(path)) return fetch(request);
    if (!(error instanceof WrongRelease)) throw error;
    // The copy lost a file that the site has replaced since. Step aside, so everything comes from the site.
    await caches.delete(SITE_CACHE);
    return request.mode === 'navigate' ? fetch(request) : Response.error();
  }
}

/** The fonts Compose fetches for letters and signs that the game's own two fonts lack. Their addresses never change content. */
async function font(request) {
  const cache = await caches.open(FONT_CACHE);
  const kept = await cache.match(request.url);
  if (kept) return kept;
  const response = await fetch(request);
  if (response.ok) await cache.put(request.url, response.clone()).catch(() => {});
  return response;
}

self.addEventListener('install', (event) => event.waitUntil(install()));
self.addEventListener('activate', (event) => event.waitUntil(activate()));

self.addEventListener('fetch', (event) => {
  const { request } = event;
  // "no-store" is how the page asks the site itself.
  if (request.method !== 'GET' || request.cache === 'no-store') return;
  const url = new URL(request.url);
  if (url.origin === FONT_ORIGIN) {
    if (url.pathname.startsWith('/s/')) event.respondWith(font(request));
    return;
  }
  const path = fileFor(url);
  if (path) event.respondWith(serve(path, request));
});

/** The player pressed a turn alert (TurnAlerts.kt): bring back the window that showed it. */
self.addEventListener('notificationclick', (event) => {
  event.notification.close();
  event.waitUntil(clients.matchAll({ type: 'window', includeUncontrolled: true }).then((open) => {
    const games = open.filter((client) => client.url.startsWith(registration.scope));
    const game = games.find((client) => client.url === event.notification.data) || games[0];
    return game ? game.focus() : clients.openWindow(registration.scope);
  }));
});

/**
 * The page asks a downloaded release to take over. Other open windows still run the old one, so at a start
 * it takes over only when there are none; [evenIfOpen] is the player asking for it.
 */
async function takeOver(evenIfOpen) {
  if (!evenIfOpen) {
    const open = await clients.matchAll({ type: 'window', includeUncontrolled: true });
    if (open.filter((client) => client.url.startsWith(registration.scope)).length > 1) return false;
  }
  await self.skipWaiting();
  return true;
}

self.addEventListener('message', (event) => {
  if (event.data?.type !== 'take-over') return;
  event.waitUntil(takeOver(event.data.evenIfOpen === true).then((done) => event.ports[0]?.postMessage(done)));
});
