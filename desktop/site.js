'use strict';

// Where the packaged game lives and which addresses the app may open. Kept free of Electron so
// `npm test` can check it with plain Node.js.

const path = require('node:path');

/**
 * The game is served inside the app under its published address, so invite and turn links made in
 * the app open for anyone, and the relay sees the origin it already accepts (docs/adr/0003).
 */
// GitHub Pages matches capitals in the path, unlike github.com, so keep the repository's own spelling.
const SITE_ORIGIN = 'https://senorsunday.github.io';
const SITE_PATH = '/Multiplayer-Card-Games/';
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

/** True for the page that holds the game, as opposed to a redirect page or a file it fetches. */
function isGamePage(address) {
  const url = parse(address);
  return isSiteUrl(address) && [SITE_PATH, `${SITE_PATH}index.html`].includes(url.pathname);
}

/**
 * Runs in the page. When Chromium's graphics process stops (a driver crash, or the switch to software
 * drawing just after start), the game's canvas stays blank for good, so load the page again. It gives
 * up after a few tries in a row, for a computer that can't draw the game at all.
 */
function recoverDrawing() {
  const KEY = 'mcg-desktop-reloads';
  let reloading = false;
  const reload = () => {
    if (reloading) return;
    const recent = JSON.parse(sessionStorage.getItem(KEY) || '[]').filter((time) => Date.now() - time < 60000);
    if (recent.length >= 5) return;
    reloading = true;
    sessionStorage.setItem(KEY, JSON.stringify([...recent, Date.now()]));
    // Give the new graphics process a moment to start.
    setTimeout(() => location.reload(), 300);
  };
  const getContext = HTMLCanvasElement.prototype.getContext;
  HTMLCanvasElement.prototype.getContext = function (type, ...rest) {
    const context = getContext.call(this, type, ...rest);
    if (type === 'webgl2') {
      if (!context) reload();
      else if (!this.mcgWatched) {
        this.mcgWatched = true;
        this.addEventListener('webglcontextlost', () => { if (this.isConnected) reload(); });
      }
    }
    return context;
  };
}

/** Adds [recoverDrawing] to the game page ahead of its own scripts. */
function withDrawingRecovery(html) {
  return html.replace('<head>', () => `<head>\n  <script>(${recoverDrawing})();</script>`);
}

function mimeType(file) {
  return MIME_TYPES[path.extname(file).toLowerCase()] || 'application/octet-stream';
}

/** The game's own interface texts in [lang], or none. [read] returns a packaged file's text by its path. */
function uiTexts(lang, read) {
  try {
    if (/^[a-z]{2,3}$/.test(lang)) return JSON.parse(read(`catalog/i18n/gameplay/${lang}.json`)).ui || {};
  } catch {
    // An incomplete download mustn't keep a window from opening or closing.
  }
  return {};
}

/** The words of the list of phones hosting a Bluetooth table, chosen as in [leaveQuestion]. */
function phoneListTexts(lang, read) {
  const texts = uiTexts(lang, read);
  return {
    title: texts.phoneListTitle || "Choose the host's phone",
    empty: texts.phoneListEmpty || 'Looking for phones nearby that host a Bluetooth table…',
    unnamed: texts.phoneListUnnamed || 'Phone without a name',
    cancel: texts.cancel || 'Cancel',
  };
}

/**
 * The words of the question asked before the window leaves a table, in the page's language [lang] (its
 * `<html lang>`). [read] returns a packaged file's text by its path. Without a translation it is English.
 */
function leaveQuestion(lang, read) {
  const texts = uiTexts(lang, read);
  return {
    message: texts.leaveTableTitle || 'Leave the table?',
    detail: texts.leaveWindowDetail || "Games in progress aren't saved here, so closing or reloading the window leaves the table.",
    leave: texts.leaveTable || 'Leave table',
    stay: texts.stayAtTable || 'Stay',
  };
}

/** True for links that may be handed to the user's browser; never `file:` or other schemes. */
function isExternalUrl(address) {
  const url = parse(address);
  return !!url && (url.protocol === 'https:' || url.protocol === 'http:');
}

module.exports = { SITE_ORIGIN, SITE_URL, DOWNLOAD_URL, isSiteUrl, siteFile, isGamePage, withDrawingRecovery, mimeType, leaveQuestion, phoneListTexts, isExternalUrl };
