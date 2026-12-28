// The game on a home screen: opens without internet and moves to newer releases whole (docs/adr/0005).
const { test, expect } = require('@playwright/test');
const { find, expectToSee, press, openLobby, startTable } = require('./game');
const { startSite } = require('./offline-site');
const spanish = require('../../core/src/commonMain/resources/catalog/i18n/lessons/es.json').games.hearts;

const SAVED = 'Saved. You can now play without internet.';
const NEWER = 'A new version is ready.';

let site;
let problems;
test.beforeEach(async ({ page }) => {
  site = await startSite();
  problems = [];
  page.on('pageerror', (error) => {
    // How WebKit reports a font that was still downloading when the page was left. fontsKept() below
    // would notice fonts that can't be downloaded at all.
    if (/^\/\/?fonts\.gstatic\.com\/.* due to access control checks\.$/.test(error.message)) return;
    problems.push(error.message);
  });
});
test.afterEach(async () => {
  await site.close();
  expect(problems).toEqual([]);
});

/** Opens the game as from a home screen, which a test browser has none of. This is how Safari says so. */
async function openFromHomeScreen(page) {
  await page.addInitScript(() => Object.defineProperty(navigator, 'standalone', { value: true }));
  await page.goto(site.url);
  await expectToSee(page, SAVED, { timeout: 45_000 });
}

/** Waits until the copy has the fonts that Compose downloads: none came in while it asked again (KeepFontsFor). */
async function fontsKept(page) {
  const count = () => page.evaluate(async () => (await (await caches.open('mcg-fonts')).keys()).length);
  let last = 0;
  let since = Date.now();
  await expect.poll(async () => {
    const now = await count();
    if (now !== last) { last = now; since = Date.now(); }
    return now > 0 && Date.now() - since > 22_000;
  }, { message: 'fonts kept', timeout: 90_000, intervals: [1000] }).toBe(true);
}

/** A newer release that says so on its page. */
const newer = { 'index.html': (page) => page.replace('<html', '<html data-release="newer"') };
const release = (page) => page.evaluate(() => document.documentElement.dataset.release || 'first');

test('a visit in the browser keeps no copy', async ({ page }) => {
  await page.goto(site.url);
  await expectToSee(page, 'Browse', { timeout: 30_000 });
  await page.waitForTimeout(1500);
  expect(await page.evaluate(async () => [...await navigator.serviceWorker.getRegistrations(), ...await caches.keys()].length)).toBe(0);
});

test('a game on the home screen plays without internet, and says what needs it', async ({ page, context }) => {
  test.setTimeout(180_000);
  await openFromHomeScreen(page);
  await fontsKept(page);
  site.goOffline();
  await context.setOffline(true);
  await page.reload();
  await expectToSee(page, 'Browse', { timeout: 30_000 });
  // A language that was never used isn't there to choose.
  await press(page, 'English');
  await press(page, /^Deutsch/);
  await expectToSee(page, /^That language isn't on this device yet\./);
  await press(page, 'OK');
  // While the message fades out it still takes the clicks.
  await expect.poll(async () => (await find(page, 'OK')).length).toBe(0);
  await page.waitForTimeout(500);
  // WebKit also reports the German texts that were meant not to load as page errors. Nothing else may fail.
  expect(problems.filter((text) => text !== 'TypeError: Load failed' && !/\/i18n\/(\w+\/)?de\.json\.$/.test(text))).toEqual([]);
  problems = [];
  // The next start doesn't try that language again.
  await page.reload();
  await expectToSee(page, 'Browse', { timeout: 30_000 });
  await press(page, 'Join');
  await expectToSee(page, /^You're offline\. Room codes and direct invites need internet\./);
  await openLobby(page, 'Hearts');
  await startTable(page);
  await expectToSee(page, 'Hearts');
});

test('a language chosen before going offline is still there without internet', async ({ page, context }) => {
  test.setTimeout(180_000);
  await openFromHomeScreen(page);
  await press(page, 'English');
  await press(page, /^Español/);
  await expectToSee(page, 'Explorar');
  await fontsKept(page);
  site.goOffline();
  await context.setOffline(true);
  await page.reload();
  await expectToSee(page, 'Explorar', { timeout: 30_000 });
  // Lessons are a file of their own that follows once the game has started.
  await press(page, 'Iniciar tutorial');
  await press(page, 'Siguiente paso');
  await expectToSee(page, spanish.turnExample);
});

test('a newer release starts at the push of a button, or by itself the next time', async ({ page }) => {
  await openFromHomeScreen(page);
  site.publish(newer);
  await page.reload();
  await expectToSee(page, NEWER, { timeout: 30_000 });
  expect(await release(page)).toBe('first');
  await press(page, 'Update');
  await expect.poll(() => release(page).catch(() => ''), { timeout: 30_000 }).toBe('newer');
  await expectToSee(page, 'Browse', { timeout: 30_000 });
  expect(await find(page, NEWER)).toEqual([]);

  site.publish({ 'index.html': (text) => text.replace('"newer"', '"newest"') });
  await page.reload();
  await expectToSee(page, NEWER, { timeout: 30_000 });
  await page.reload();
  await expect.poll(() => release(page).catch(() => ''), { timeout: 30_000 }).toBe('newest');
  await expectToSee(page, 'Browse', { timeout: 30_000 });
  expect((await page.evaluate(() => caches.keys())).filter((name) => name.startsWith('mcg-site-'))).toHaveLength(1);
});

test('a release that arrives damaged is not used', async ({ page }) => {
  await openFromHomeScreen(page);
  site.publish({ ...newer, 'cardgames.js': (text) => `${text}\n// newer` });
  site.damage('cardgames.js');
  site.asked.length = 0;
  await page.reload();
  await expect.poll(() => site.asked.includes('cardgames.js'), { timeout: 30_000 }).toBe(true);
  await page.waitForTimeout(1000);
  await page.reload();
  await expectToSee(page, 'Browse', { timeout: 30_000 });
  expect(await release(page)).toBe('first');
  expect(await find(page, NEWER)).toEqual([]);

  site.mend();
  await page.reload();
  await expectToSee(page, NEWER, { timeout: 30_000 });
});
