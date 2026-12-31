const base = require('@playwright/test');
const { LEAVE, click, find, expectToSee, press, settled, openHome, useTestRelay, hostTable, joinRoom, hand } = require('./game');
const { expect } = base;

const DRAW = 'Draw from the stock';

/** Two players on browsers of their own: whichever engine is being tested hosts, and the other one joins. */
const test = base.test.extend({
  // A script error leaves the page drawn but dead, so any of them fails the test.
  problems: async ({}, use) => {
    const problems = [];
    await use(problems);
    expect(problems).toEqual([]);
  },
  host: async ({ page, problems }, use) => {
    page.on('pageerror', (error) => problems.push(`host: ${error.message}`));
    await useTestRelay(page.context());
    await openHome(page);
    await use(page);
  },
  guest: async ({ playwright, browserName, baseURL, viewport, locale, problems }, use) => {
    const browser = await playwright[browserName === 'webkit' ? 'chromium' : 'webkit'].launch();
    const context = await browser.newContext({ baseURL, viewport, locale });
    await useTestRelay(context);
    const page = await context.newPage();
    page.on('pageerror', (error) => problems.push(`guest: ${error.message}`));
    await openHome(page);
    await use(page);
    await browser.close();
  },
});

const names = (cards) => cards.map((card) => card.text).sort();

/** Hosts Gin Rummy, seats a guest called Robin, and returns once each has been dealt ten cards. */
async function meet(host, guest) {
  const code = await hostTable(host, 'Gin Rummy');
  await joinRoom(guest, code, 'Robin');
  await expectToSee(host, /^Robin\s/);
  await expect.poll(async () => (await hand(host, 'Player')).length, { message: "the host's hand" }).toBe(10);
  await expect.poll(async () => (await hand(guest, 'Robin')).length, { message: "the guest's hand" }).toBe(10);
}

/** Draws from the stock and throws a card away on [page]. */
async function takeTurn(page, player) {
  await press(page, DRAW);
  await expect.poll(async () => (await hand(page, player)).length).toBe(11);
  const [card] = await hand(page, player);
  await click(page, card);
  // A chosen card rises, and only then can it be thrown away.
  await expect.poll(async () => (await find(page, card.text)).pop().y, { message: `${card.text} chosen` }).toBeLessThan(card.y);
  await press(page, 'Discard');
  await expect.poll(async () => (await hand(page, player)).length).toBe(10);
}

test('two players meet by room code and take turns', async ({ host, guest }) => {
  await meet(host, guest);
  const [hosts, guests] = [names(await hand(host, 'Player')), names(await hand(guest, 'Robin'))];
  expect(hosts.filter((card) => guests.includes(card)), 'cards in both hands').toEqual([]);

  // Whoever didn't deal is asked about the first card, then the other, and then they take turns.
  const hostStarts = (await find(host, 'Pass')).length > 0;
  const players = [{ page: host, name: 'Player' }, { page: guest, name: 'Robin' }];
  if (!hostStarts) players.reverse();
  for (const { page } of players) await press(page, 'Pass');
  for (const { page, name } of players) {
    await takeTurn(page, name);
    // Both screens say so, whoever moved, on a line of the last few events.
    for (const other of players) await expectToSee(other.page, new RegExp(`^${name} discards `, 'm'));
  }
});

test('a callout reaches the other player', async ({ host, guest }) => {
  await meet(host, guest);
  const screens = [host, guest];
  for (const [page, name] of [[guest, 'Robin'], [host, 'Player']]) {
    // The buttons are the last thing on the table, which can be scrolled partly under the player's hand.
    await page.mouse.move(1000, 450);
    await page.mouse.wheel(0, 2000);
    const [button] = await settled(page, 'Nice Play!');
    await click(page, button);
    const line = `${name}: "Nice Play!"`;
    await Promise.all(screens.map((screen) => expectToSee(screen, line)));
    // It goes away by itself.
    for (const screen of screens) await expect.poll(async () => (await find(screen, line)).length, { timeout: 15_000 }).toBe(0);
  }
});

test('a guest who reloads the page gets the same Seat back', async ({ host, guest }) => {
  await meet(host, guest);
  const before = names(await hand(guest, 'Robin'));

  guest.on('dialog', (dialog) => dialog.accept());
  await guest.reload();
  // The address keeps the room code, so there is nothing to type.
  await expectToSee(guest, 'Room code', { timeout: 30_000 });
  await press(guest, 'Join');
  await expectToSee(guest, LEAVE);
  await expect.poll(async () => names(await hand(guest, 'Robin'))).toEqual(before);
});
