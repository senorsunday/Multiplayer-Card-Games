'use strict';

// Where the packaged game lives and which addresses the app may open. Kept free of Electron so
// `npm test` can check it with plain Node.js.

const path = require('node:path');

/**
 * The game is served inside the app under its published address, so invite and turn links made in
 * the app open for anyone, and the relay sees the origin it already accepts (docs/adr/0003).
 */
const SITE_ORIGIN = 'https://senorsunday.github.io';
const SITE_PATH = '/multiplayer-card-games/';
const SITE_URL = SITE_ORIGIN + SITE_PATH;
const DOWNLOAD_URL = `${SITE_URL}download/`;

const MIME_TYPES = {
  '.css': 'text/css; charset=utf-8',
  '.html': 'text/html; charset=utf-8',
  '.js': 'text/javascript; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.md': 'text/plain; charset=utf-8',
  '.mjs': 'text/javascript; charset=utf-8',
  '.png': 'image/png',
  '.svg': 'image/svg+xml',
  '.ttf': 'font/ttf',
  '.txt': 'text/plain; charset=utf-8',
  // Browsers compile WebAssembly while it loads only with this exact type.
  '.wasm': 'application/wasm',
};

function parse(address) {
  try {
    return new URL(address);
  } catch {
    return null;
  }
}

/** True when [address] is a page of the game itself. */
function isSiteUrl(address) {
  const url = parse(address);
  return !!url && url.origin === SITE_ORIGIN && url.pathname.startsWith(SITE_PATH);
}

/** The packaged file under [root] that answers [address], or null when it isn't part of the site. */
function siteFile(root, address) {
  if (!isSiteUrl(address)) return null;
  let relative;
  try {
    relative = decodeURIComponent(new URL(address).pathname.slice(SITE_PATH.length));
  } catch {
    return null;
  }
  if (relative === '' || relative.endsWith('/')) relative += 'index.html';
  if (relative.includes('\0') || relative.includes('\\')) return null;
  const base = path.resolve(root);
  const file = path.resolve(base, relative);
  return file.startsWith(base + path.sep) ? file : null;
}

function mimeType(file) {
  return MIME_TYPES[path.extname(file).toLowerCase()] || 'application/octet-stream';
}

/** True for links that may be handed to the user's browser; never `file:` or other schemes. */
function isExternalUrl(address) {
  const url = parse(address);
  return !!url && (url.protocol === 'https:' || url.protocol === 'http:');
}

module.exports = { SITE_ORIGIN, SITE_URL, DOWNLOAD_URL, isSiteUrl, siteFile, mimeType, isExternalUrl };
