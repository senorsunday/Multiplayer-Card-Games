'use strict';

const { app, BrowserWindow, Menu, dialog, session, shell } = require('electron');
const { readFileSync } = require('node:fs');
const fs = require('node:fs/promises');
const path = require('node:path');
const { SITE_ORIGIN, SITE_URL, DOWNLOAD_URL, isSiteUrl, siteFile, isGamePage, withDrawingRecovery, mimeType, leaveQuestion, isExternalUrl } = require('./site');

// Packaged builds carry the site; `npm start` uses the one Gradle built.
const SITE_ROOT = app.isPackaged
  ? path.join(__dirname, 'site')
  : path.join(__dirname, '..', 'web', 'build', 'dist', 'wasmJs', 'productionExecutable');

// Microphone and camera are for joining by sound and by QR code.
const ALLOWED_PERMISSIONS = new Set(['media', 'clipboard-sanitized-write', 'fullscreen']);

// The game draws with WebGL. Computers without a usable graphics driver draw it in software instead,
// which Chromium allows only on request; the page being drawn is always the packaged one.
app.commandLine.appendSwitch('enable-unsafe-swiftshader');

let mainWindow = null;

async function serveSite(request) {
  const file = siteFile(SITE_ROOT, request.url);
  if (!file) return new Response('Not part of the game', { status: 403 });
  try {
    const body = await fs.readFile(file);
    return new Response(isGamePage(request.url) ? withDrawingRecovery(body.toString('utf8')) : body, { headers: { 'content-type': mimeType(file) } });
  } catch {
    return new Response('Not found', { status: 404 });
  }
}

function openExternal(address) {
  if (isExternalUrl(address)) shell.openExternal(address);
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
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: true,
      spellcheck: false,
      // A Hub must keep answering its Guests while its window is behind another one.
      backgroundThrottling: false,
    },
  });
  // The page sets its title and language together, on every screen and whenever the language changes.
  let pageLanguage = 'en';
  const page = mainWindow.webContents;
  page.on('page-title-updated', () => {
    page.executeJavaScript('document.documentElement.lang')
      .then((lang) => { pageLanguage = String(lang); }, () => {});
  });
  // The game asks not to be closed or reloaded while a table is open. Electron would then just
  // refuse without a word, so ask here instead.
  page.on('will-prevent-unload', (event) => {
    // The window waits for this answer, so the text is read at once.
    const question = leaveQuestion(pageLanguage, (file) => readFileSync(path.join(SITE_ROOT, file), 'utf8'));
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
  mainWindow.on('closed', () => { mainWindow = null; });
  mainWindow.loadURL(SITE_URL);
}

function buildMenu() {
  const help = {
    role: 'help',
    submenu: [
      { label: 'Get the latest version', click: () => openExternal(DOWNLOAD_URL) },
      { label: 'Play in the browser', click: () => openExternal(SITE_URL) },
    ],
  };
  return Menu.buildFromTemplate([
    ...(process.platform === 'darwin' ? [{ role: 'appMenu' }] : []),
    { role: 'fileMenu' },
    { role: 'editMenu' },
    { role: 'viewMenu' },
    { role: 'windowMenu' },
    help,
  ]);
}

// A second copy would share the first one's saved games, so bring the first one forward instead.
if (!app.requestSingleInstanceLock()) {
  app.quit();
} else {
  app.on('second-instance', () => {
    if (!mainWindow) return;
    if (mainWindow.isMinimized()) mainWindow.restore();
    mainWindow.focus();
  });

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
    Menu.setApplicationMenu(buildMenu());
    createWindow();
    app.on('activate', () => { if (!mainWindow) createWindow(); });
  });

  app.on('window-all-closed', () => { if (process.platform !== 'darwin') app.quit(); });
}
