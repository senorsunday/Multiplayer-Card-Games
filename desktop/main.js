'use strict';

const { app, BrowserWindow, Menu, dialog, session, shell } = require('electron');
const { readFileSync } = require('node:fs');
const fs = require('node:fs/promises');
const path = require('node:path');
const { SITE_ORIGIN, SITE_URL, isSiteUrl, siteFile, fontFile, isGamePage, withDrawingRecovery, mimeType, leaveQuestion, phoneListTexts, menuTemplate, isExternalUrl } = require('./site');
const { phonePicker } = require('./phone-picker');

// Packaged builds carry the site; `npm start` uses the one Gradle built.
const SITE_ROOT = app.isPackaged
  ? path.join(__dirname, 'site')
  : path.join(__dirname, '..', 'web', 'build', 'dist', 'wasmJs', 'productionExecutable');
const FONT_ROOT = path.join(__dirname, 'fonts');

// Microphone and camera are for joining by sound and by QR code. Bluetooth asks through the list of phones instead.
// Notifications are turn alerts, which the game sends only once the player turns them on.
const ALLOWED_PERMISSIONS = new Set(['media', 'clipboard-sanitized-write', 'fullscreen', 'notifications']);

// Windows shows notifications only from an app it knows by the name on its Start menu shortcut, the
// appId in electron-builder.yml.
if (process.platform === 'win32') app.setAppUserModelId('com.cardgames.desktop');

// The game draws with WebGL. Computers without a usable graphics driver draw it in software instead,
// which Chromium allows only on request; the page being drawn is always the packaged one.
app.commandLine.appendSwitch('enable-unsafe-swiftshader');

let mainWindow = null;
let pageLanguage = 'en';

async function serveFont(file) {
  // The page is on another address than the fonts, so the answer has to allow it, as Google's does.
  const headers = { 'access-control-allow-origin': '*' };
  try {
    return new Response(await fs.readFile(file), { headers: { ...headers, 'content-type': mimeType(file) } });
  } catch {
    return new Response('Not found', { status: 404, headers });
  }
}

async function serveSite(request) {
  const font = fontFile(FONT_ROOT, request.url);
  if (font) return serveFont(font);
  const file = siteFile(SITE_ROOT, request.url);
  if (!file) return new Response('Not part of the game', { status: 403 });
  try {
    const body = await fs.readFile(file);
    return new Response(isGamePage(request.url) ? withDrawingRecovery(body.toString('utf8')) : body, { headers: { 'content-type': mimeType(file) } });
  } catch {
    return new Response('Not found', { status: 404 });
  }
}

function readSiteFile(file) {
  return readFileSync(path.join(SITE_ROOT, file), 'utf8');
}

function openExternal(address) {
  if (isExternalUrl(address)) shell.openExternal(address);
}

/** The window for [phonePicker]. */
function openPhoneList(language, onPick) {
  const texts = { lang: language, ...phoneListTexts(language, readSiteFile) };
  const list = new BrowserWindow({
    parent: mainWindow,
    modal: true,
    width: 440,
    height: 420,
    minimizable: false,
    maximizable: false,
    fullscreenable: false,
    show: false,
    backgroundColor: '#0f3d2e',
    title: texts.title,
    webPreferences: {
      preload: path.join(__dirname, 'phone-picker-preload.js'),
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: true,
    },
  });
  list.removeMenu();
  let phones = [];
  let loaded = false;
  const send = () => { if (loaded && !list.isDestroyed()) list.webContents.send('phones', texts, phones); };
  list.webContents.ipc.on('pick', (_event, id) => onPick(String(id)));
  list.on('closed', () => onPick(''));
  list.webContents.once('did-finish-load', () => { loaded = true; send(); });
  list.once('ready-to-show', () => list.show());
  list.loadFile(path.join(__dirname, 'phone-picker.html'));
  return {
    show(found) { phones = found; send(); },
    close() { if (!list.isDestroyed()) list.destroy(); },
  };
}

function bringForward() {
  if (!mainWindow) return;
  if (mainWindow.isMinimized()) mainWindow.restore();
  mainWindow.show();
  mainWindow.focus();
}

function createWindow() {
  mainWindow = new BrowserWindow({
    width: 1200,
    height: 820,
    minWidth: 360,
    minHeight: 480,
    backgroundColor: '#0f3d2e',
    title: 'Multiplayer Card Games',
    icon: process.platform === 'linux' ? path.join(__dirname, 'build', 'icon.png') : undefined,
    webPreferences: {
      preload: path.join(__dirname, 'page-preload.js'),
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: true,
      spellcheck: false,
      // A Hub must keep answering its Guests while its window is behind another one.
      backgroundThrottling: false,
    },
  });
  // The page sets its title and language together, on every screen and whenever the language changes.
  const page = mainWindow.webContents;
  page.on('page-title-updated', () => {
    page.executeJavaScript('document.documentElement.lang')
      .then((lang) => {
        if (lang === pageLanguage) return;
        pageLanguage = String(lang);
        showMenu(pageLanguage);
      }).catch(() => {});
  });
  // The game asks not to be closed or reloaded while a table is open. Electron would then just
  // refuse without a word, so ask here instead.
  page.on('will-prevent-unload', (event) => {
    // The window waits for this answer, so the text is read at once.
    const question = leaveQuestion(pageLanguage, readSiteFile);
    const choice = dialog.showMessageBoxSync(mainWindow, {
      type: 'question',
      message: question.message,
      detail: question.detail,
      buttons: [question.leave, question.stay],
      defaultId: 1,
      cancelId: 1,
    });
    // Preventing this event means going ahead with closing or reloading.
    if (choice === 0) event.preventDefault();
  });
  // See page-preload.js.
  page.ipc.on('come-forward', bringForward);
  page.ipc.on('want-attention', (_event, wanted) => {
    // On a Mac flashFrame would keep the icon in the dock bouncing until the player comes back; once is enough.
    if (process.platform !== 'darwin') mainWindow?.flashFrame(wanted === true);
    else if (wanted === true) app.dock?.bounce();
  });
  page.on('select-bluetooth-device', phonePicker((onPick) => openPhoneList(pageLanguage, onPick)));
  mainWindow.on('closed', () => { mainWindow = null; });
  mainWindow.loadURL(SITE_URL);
}

function showMenu(lang) {
  Menu.setApplicationMenu(Menu.buildFromTemplate(menuTemplate(lang, readSiteFile, {
    mac: process.platform === 'darwin',
    appName: app.name,
    open: openExternal,
  })));
}

// A second copy would share the first one's saved games, so bring the first one forward instead.
if (!app.requestSingleInstanceLock()) {
  app.quit();
} else {
  app.on('second-instance', bringForward);

  app.on('web-contents-created', (_event, contents) => {
    contents.setWindowOpenHandler(({ url }) => {
      openExternal(url);
      return { action: 'deny' };
    });
    contents.on('will-navigate', (event) => {
      if (isSiteUrl(event.url)) return;
      event.preventDefault();
      openExternal(event.url);
    });
  });

  app.whenReady().then(() => {
    const ses = session.defaultSession;
    // Every https request is answered from the packaged files, so the app never loads remote code.
    ses.protocol.handle('https', serveSite);
    ses.setPermissionRequestHandler((_contents, permission, callback, details) => {
      callback(ALLOWED_PERMISSIONS.has(permission) && isSiteUrl(details.requestingUrl));
    });
    ses.setPermissionCheckHandler((_contents, permission, requestingOrigin) =>
      ALLOWED_PERMISSIONS.has(permission) && requestingOrigin.replace(/\/$/, '') === SITE_ORIGIN);
    // Spell checking would download dictionaries from Google.
    ses.setSpellCheckerEnabled(false);
    ses.setSpellCheckerLanguages([]);
    showMenu(pageLanguage);
    createWindow();
    app.on('activate', () => { if (!mainWindow) createWindow(); });
  });

  app.on('window-all-closed', () => { if (process.platform !== 'darwin') app.quit(); });
}
