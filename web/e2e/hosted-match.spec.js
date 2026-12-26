// A browser hosts a table that a second browser joins with a room code, through a relay of the test's own.
const { test, expect } = require('@playwright/test');
const { execFileSync, spawn } = require('node:child_process');
const { mkdtempSync, rmSync } = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { LEAVE, find, expectToSee, press, openHome, openLobby, startTable } = require('./game');

const CARD = /^\S+ of (Clubs|Diamonds|Hearts|Spades)$/;
const GAME = 'Gin Rummy';

let folder;
let relay;
let port;

test.beforeAll(({}, testInfo) => {
  folder = mkdtempSync(path.join(os.tmpdir(), 'relay-'));
  execFileSync('go', ['build', '-o', path.join(folder, 'relay'), '.'], { cwd: path.join(__dirname, '../../signaling-server') });
  port = 18200 + testInfo.parallelIndex;
});
test.afterAll(() => rmSync(folder, { recursive: true, force: true }));
test.beforeEach(() => startRelay());
test.afterEach(() => stopRelay());

async function startRelay() {
  relay = spawn(path.join(folder, 'relay'), { env: { ...process.env, PORT: String(port), ALLOWED_ORIGINS: 'http://localhost:8123' } });
  await expect.poll(() => fetch(`http://127.0.0.1:${port}/healthz`).then((r) => r.ok, () => false)).toBe(true);
}

async function stopRelay() {
  const gone = new Promise((done) => relay.once('exit', done));
  relay.kill('SIGKILL');
  await gone;
}

/** A browser of its own, with its own player identity, that uses the test's relay. */
async function newPlayer(browser) {
  const context = await browser.newContext();
  await context.addInitScript((url) => localStorage.setItem('mcg.relayUrl.v1', url), `ws://localhost:${port}/ws`);
  return newTab(context);
}

async function newTab(context) {
  const page = await context.newPage();
  // Others are playing at the table, so the browser asks before a reload.
  page.on('dialog', (dialog) => dialog.accept());
  return page;
}

/** The cards face up on [page], its player's hand among them. */
const cards = async (page) => (await find(page, CARD)).map((card) => card.text).sort();

const roomCode = async (page) => {
  await expectToSee(page, /^Room code [A-Z0-9]{6}$/, { timeout: 20_000 });
  return (await find(page, /^Room code [A-Z0-9]{6}$/))[0].text.slice(-6);
};

async function join(page, code) {
  await page.goto(`/#join=${code}`);
  await expectToSee(page, 'Join a table', { timeout: 30_000 });
  await press(page, 'Join');
  await expectToSee(page, LEAVE, { timeout: 20_000 });
}

/** A two-player table hosted on one page and joined on the other, with the host's dialog closed. */
async function sharedTable(browser) {
  const host = await newPlayer(browser);
  await openHome(host);
  await openLobby(host, GAME);
  await press(host, 'Player 2');
  await press(host, 'Human');
  await host.waitForTimeout(500);
  await press(host, /^Local: Pass-and-Play/);
  await press(host, /^Remote: Relay room code/);
  await host.waitForTimeout(500);
  await startTable(host);
  const code = await roomCode(host);
  const guest = await newPlayer(browser);
  await join(guest, code);
  await press(host, 'Close');
  await expect.poll(async () => (await cards(host)).length).toBeGreaterThan(9);
  return { host, guest, code };
}

async function resume(page) {
  await expectToSee(page, 'Continue Playing', { timeout: 30_000 });
  await press(page, 'Resume');
  await expectToSee(page, LEAVE);
}

test('a guest keeps their seat when the host reloads the page', async ({ browser }) => {
  const { host, guest, code } = await sharedTable(browser);
  const before = { host: await cards(host), guest: await cards(guest) };

  await host.reload();
  await expectToSee(guest, /^Lost the connection to the host/);
  await resume(host);
  await expect.poll(async () => (await find(guest, /^Lost the connection to the host/)).length).toBe(0);
  expect({ host: await cards(host), guest: await cards(guest) }).toEqual(before);

  // The game goes on: whoever is on turn passes the first card, and then the other may.
  const [first, second] = (await find(host, 'Pass')).length ? [host, guest] : [guest, host];
  await press(first, 'Pass');
  await press(second, 'Pass');
  await press(host, 'Connections');
  expect(await roomCode(host)).toBe(code);
  await expectToSee(host, /Connected/);
});
