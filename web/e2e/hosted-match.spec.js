// A browser hosts a table that a second browser joins with a room code, through a relay of the test's own.
const { test, expect } = require('@playwright/test');
const { execFileSync, spawn } = require('node:child_process');
const { mkdtempSync, rmSync } = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { CARD, LEAVE, find, expectToSee, press, settled, openHome, hostTable } = require('./game');

const GAME = 'Gin Rummy';
const LOST_HOST = /^Lost the connection to the host/;

// Two browsers, and the site opened three or four times.
test.setTimeout(120_000);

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

/** A two-player table hosted on one page and joined on the other. */
async function sharedTable(browser, game = GAME) {
  const host = await newPlayer(browser);
  await openHome(host);
  const code = await hostTable(host, game);
  const guest = await newPlayer(browser);
  await join(guest, code);
  await expect.poll(async () => (await cards(host)).length).toBeGreaterThan(5);
  return { host, guest, code };
}

async function resume(page) {
  await expectToSee(page, 'Continue Playing', { timeout: 30_000 });
  await press(page, 'Resume');
}

test('a guest keeps their seat when the host reloads the page', async ({ browser }) => {
  const { host, guest } = await sharedTable(browser);
  const before = [await cards(host), await cards(guest)];

  await host.reload();
  await expectToSee(guest, LOST_HOST);
  await resume(host);
  await expectToSee(host, LEAVE);
  await expect.poll(async () => (await find(guest, LOST_HOST)).length, { timeout: 20_000 }).toBe(0);
  expect([await cards(host), await cards(guest)]).toEqual(before);

  // The player who didn't deal may pass the first card, and then it's the host's turn.
  await press(guest, 'Pass');
  await press(host, 'Pass');
});

test('a host whose room has closed gets a new code, and it brings the guest back to their seat', async ({ browser }) => {
  const { host, guest, code } = await sharedTable(browser);
  const before = [await cards(host), await cards(guest)];
  const profile = host.context();

  // The tab is gone without a word, and by the time the host is back so is the room.
  await host.close();
  await stopRelay();
  await startRelay();
  const back = await newTab(profile);
  await openHome(back);
  await resume(back);
  await expectToSee(back, 'The old room has closed. Send everyone this new room code.', { timeout: 20_000 });
  const newCode = await roomCode(back);
  expect(newCode).not.toBe(code);

  await guest.goto('about:blank');
  await join(guest, newCode);
  await press(back, 'Close');
  await expect.poll(async () => [await cards(back), await cards(guest)]).toEqual(before);
});

test('a host at the table hears that the room has a new code after the relay restarts', async ({ browser }) => {
  const { host, guest, code } = await sharedTable(browser);
  const before = [await cards(host), await cards(guest)];

  await stopRelay();
  await startRelay();
  await expectToSee(host, 'The old room has closed. Send everyone this new room code.', { timeout: 40_000 });
  const newCode = await roomCode(host);
  expect(newCode).not.toBe(code);

  await guest.goto('about:blank');
  await join(guest, newCode);
  await press(host, 'Close');
  await expect.poll(async () => [await cards(host), await cards(guest)]).toEqual(before);
});

test('a guest hears that the host did not take their cards', async ({ browser }) => {
  const { guest } = await sharedTable(browser, 'Classic Rummy & Rummy 500');
  // The player who didn't deal starts.
  await press(guest, 'Draw from the stock');
  // The hand makes room for the card.
  await expectToSee(guest, 'Meld / Discard');
  const shown = (await settled(guest, CARD)).filter((card) => card.y > 500);
  const other = shown.find((card) => card.text.split(' ')[0] !== shown[0].text.split(' ')[0]);
  await press(guest, shown[0].text);
  await press(guest, other.text);
  await press(guest, /^Meld \/ Discard/);
  await expectToSee(guest, /^That move is not legal right now\./);
});

test('a shared table open in one tab is not opened in another', async ({ browser }) => {
  const { host } = await sharedTable(browser);
  const other = await newTab(host.context());
  await openHome(other);
  await resume(other);
  await expectToSee(other, 'This game is already open in another tab.');
});
