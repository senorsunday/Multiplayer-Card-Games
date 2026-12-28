// The language a player chooses stays after a reload, over the browser's own.
const { test, expect } = require('@playwright/test');
const { find, expectToSee, press, openHome } = require('./game');
const spanish = require('../../core/src/commonMain/resources/catalog/i18n/lessons/es.json').games.hearts;

let problems;
test.beforeEach(({ page }) => {
  problems = [];
  page.on('pageerror', (error) => problems.push(error.message));
});
test.afterEach(() => expect(problems).toEqual([]));

const pageLanguage = (page) => page.evaluate(() => document.documentElement.lang);

test('a chosen language is still there after a reload, also while the game loads', async ({ page }) => {
  await openHome(page);
  await press(page, 'English');
  await press(page, /^Deutsch/);
  await expectToSee(page, 'Entdecken');

  await page.reload();
  await expectToSee(page, 'Entdecken', { timeout: 30_000 });
  expect(await pageLanguage(page)).toBe('de');

  // Before the game starts, the page itself says what is going on.
  await page.route('**/cardgames.js', (route) => route.abort());
  await page.reload();
  await expect(page.locator('#retry')).toHaveText('Noch einmal versuchen');
  await expect(page.locator('#retry')).toBeVisible();
});

test('a lesson is in the chosen language, also when its texts come late', async ({ page }) => {
  let deliver;
  const late = new Promise((resolve) => { deliver = resolve; });
  await page.route('**/lessons/es.json', async (route) => { await late; await route.continue(); });
  await openHome(page);
  await press(page, 'English');
  await press(page, /^Español/);
  await expectToSee(page, 'Explorar');
  await press(page, 'Iniciar tutorial');
  await press(page, 'Siguiente paso');
  // The game doesn't wait for the texts: the step shows its English example until they are here.
  await expectToSee(page, /^The holder of 2♣ always leads/);
  deliver();
  await expectToSee(page, spanish.turnExample);
  await press(page, 'Siguiente paso');
  await expectToSee(page, spanish.signatureExample);
  await press(page, 'Siguiente paso');
  await expectToSee(page, spanish.scoringExample);
  await press(page, 'Siguiente paso');
  await expectToSee(page, spanish.strategyTip);
  expect((await find(page, /\b(the|your|you)\b/i)).map((e) => e.text)).toEqual([]);
});

test.describe('in a German browser', () => {
  test.use({ locale: 'de-DE' });

  test('English stays when chosen, until the player goes back to the browser language', async ({ page }) => {
    await page.goto('/');
    await expectToSee(page, 'Entdecken', { timeout: 30_000 });
    await press(page, 'Deutsch');
    await press(page, /^English/);
    await expectToSee(page, 'Browse');

    await page.reload();
    await expectToSee(page, 'Browse', { timeout: 30_000 });
    expect(await pageLanguage(page)).toBe('en');

    await press(page, 'English');
    await press(page, /^System Default \(Deutsch\)/);
    await expectToSee(page, 'Entdecken');
    await page.reload();
    await expectToSee(page, 'Entdecken', { timeout: 30_000 });
  });
});
