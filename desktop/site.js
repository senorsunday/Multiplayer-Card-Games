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
const SOURCE_URL = 'https://github.com/senorsunday/Multiplayer-Card-Games';
/** Where Compose looks for the letters that the game's own fonts lack. The app carries those fonts and answers for it. */
const FONT_ORIGIN = 'https://fonts.gstatic.com';
const FONT_NAME = /^[a-z0-9]+\/v\d+\/[\w-]+(?:\.\d+)?\.woff2$/;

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
  '.woff2': 'font/woff2',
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
  // Keeps a copy for games on a home screen (docs/adr/0005). Here it would go on serving old files after an update.
  if (relative === 'sw.js') return null;
  const base = path.resolve(root);
  const file = path.resolve(base, relative);
  return file.startsWith(base + path.sep) ? file : null;
}

/** The packaged font under [root] that answers [address], or null when it isn't one that Compose asks for. */
function fontFile(root, address) {
  const url = parse(address);
  if (!url || url.origin !== FONT_ORIGIN || !url.pathname.startsWith('/s/')) return null;
  const name = url.pathname.slice('/s/'.length);
  return FONT_NAME.test(name) ? path.join(path.resolve(root), ...name.split('/')) : null;
}

/** The fonts that a compiled WebAssembly file names, as in `notosansjp/v56/….woff2`. */
function fontsNamedIn(bytes) {
  const names = new Set();
  // Kotlin keeps its texts with one or two bytes a letter, and two-byte ones may start at an odd place.
  for (const text of [bytes.toString('latin1'), bytes.toString('utf16le'), bytes.subarray(1).toString('utf16le')]) {
    for (const [name] of text.matchAll(/noto[a-z0-9]*\/v\d+\/[\w-]+(?:\.\d+)?\.woff2/g)) names.add(name);
  }
  return names;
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

/**
 * One section of the game's texts in the page's language [lang] (its `<html lang>`). [read] returns a
 * packaged file's text by its path. Empty when there is none, which leaves the caller's English.
 */
function gameTexts(lang, section, read) {
  try {
    if (/^[a-z]{2,3}$/.test(lang)) return JSON.parse(read(`catalog/i18n/gameplay/${lang}.json`))[section] || {};
  } catch {
    // An incomplete download mustn't keep the window from opening or closing.
  }
  return {};
}

/** The words of the list of phones hosting a Bluetooth table. */
function phoneListTexts(lang, read) {
  const texts = gameTexts(lang, 'ui', read);
  return {
    title: texts.phoneListTitle || "Choose the host's phone",
    empty: texts.phoneListEmpty || 'Looking for phones nearby that host a Bluetooth table…',
    unnamed: texts.phoneListUnnamed || 'Phone without a name',
    cancel: texts.cancel || 'Cancel',
  };
}

/** The words of the question asked before the window leaves a table. */
function leaveQuestion(lang, read) {
  const texts = gameTexts(lang, 'ui', read);
  return {
    message: texts.leaveTableTitle || 'Leave the table?',
    detail: texts.leaveWindowDetail || "Games in progress aren't saved here, so closing or reloading the window leaves the table.",
    leave: texts.leaveTable || 'Leave table',
    stay: texts.stayAtTable || 'Stay',
  };
}

const MENU_ENGLISH = {
  file: 'File', edit: 'Edit', view: 'View', window: 'Window', help: 'Help',
  closeWindow: 'Close window', exit: 'Exit',
  undo: 'Undo', redo: 'Redo', cut: 'Cut', copy: 'Copy', paste: 'Paste', pasteMatchStyle: 'Paste and match style', delete: 'Delete', selectAll: 'Select all',
  reload: 'Reload', forceReload: 'Force reload', devTools: 'Developer tools', actualSize: 'Actual size', zoomIn: 'Zoom in', zoomOut: 'Zoom out', fullScreen: 'Full screen',
  minimize: 'Minimize', zoomWindow: 'Zoom', bringToFront: 'Bring all to front',
  latestVersion: 'Get the latest version', playInBrowser: 'Play in the browser', sourceCode: 'View the source code on GitHub',
  about: 'About %s', services: 'Services', hide: 'Hide %s', hideOthers: 'Hide others', showAll: 'Show all', quit: 'Quit %s',
};

/**
 * The menu bar in the page's language, as a template for Electron's `Menu`. Electron names its standard
 * items in English only, so each gets its label here. [open] opens an address in the user's browser.
 */
function menuTemplate(lang, read, { mac, appName, open }) {
  const texts = gameTexts(lang, 'desktop', read);
  const label = (key) => (texts[key] || MENU_ENGLISH[key]).replace('%s', () => appName);
  const item = (role, key) => ({ role, label: label(key) });
  const line = { type: 'separator' };
  return [
    ...(mac ? [{
      role: 'appMenu',
      label: appName,
      submenu: [item('about', 'about'), line, item('services', 'services'), line, item('hide', 'hide'), item('hideOthers', 'hideOthers'), item('unhide', 'showAll'), line, item('quit', 'quit')],
    }] : []),
    { role: 'fileMenu', label: label('file'), submenu: [mac ? item('close', 'closeWindow') : item('quit', 'exit')] },
    {
      role: 'editMenu',
      label: label('edit'),
      submenu: [
        item('undo', 'undo'), item('redo', 'redo'), line, item('cut', 'cut'), item('copy', 'copy'), item('paste', 'paste'),
        ...(mac ? [item('pasteAndMatchStyle', 'pasteMatchStyle')] : []), item('delete', 'delete'), item('selectAll', 'selectAll'),
      ],
    },
    {
      role: 'viewMenu',
      label: label('view'),
      submenu: [
        item('reload', 'reload'), item('forceReload', 'forceReload'), item('toggleDevTools', 'devTools'), line,
        item('resetZoom', 'actualSize'), item('zoomIn', 'zoomIn'), item('zoomOut', 'zoomOut'), line, item('togglefullscreen', 'fullScreen'),
      ],
    },
    {
      role: 'windowMenu',
      label: label('window'),
      submenu: [item('minimize', 'minimize'), item('zoom', 'zoomWindow'), ...(mac ? [line, item('front', 'bringToFront')] : [item('close', 'closeWindow')])],
    },
    {
      role: 'help',
      label: label('help'),
      submenu: [
        { label: label('latestVersion'), click: () => open(DOWNLOAD_URL) },
        { label: label('playInBrowser'), click: () => open(SITE_URL) },
        { label: label('sourceCode'), click: () => open(SOURCE_URL) },
      ],
    },
  ];
}

/** True for links that may be handed to the user's browser; never `file:` or other schemes. */
function isExternalUrl(address) {
  const url = parse(address);
  return !!url && (url.protocol === 'https:' || url.protocol === 'http:');
}

module.exports = { SITE_ORIGIN, SITE_URL, DOWNLOAD_URL, SOURCE_URL, FONT_ORIGIN, isSiteUrl, siteFile, fontFile, fontsNamedIn, isGamePage, withDrawingRecovery, mimeType, leaveQuestion, phoneListTexts, menuTemplate, isExternalUrl };
