const { test, expect } = require('@playwright/test');
const { CARD, LEAVE, find, click, expectToSee, expectDrawn, press, settled, openHome, search, listedGames, readOut, openLobby, startTable, hand } = require('./game');

// A script error leaves the page drawn but dead, so any of them fails the test.
let problems;
test.beforeEach(async ({ page }) => {
  problems = [];
  page.on('pageerror', (error) => problems.push(error.message));
  await openHome(page);
});
test.afterEach(() => expect(problems).toEqual([]));

/** One game from each family, and a second real-time one, which slaps instead of racing. */
const GAMES = [
  'Hearts', "Texas Hold'em", 'Crazy Eights / Mau-Mau', 'Gin Rummy', 'Scopa', 'Speed / Spit', 'Snap',
  'Cheat / I Doubt It', 'Six-Card Golf (2×3 Classic)', 'Cribbage', 'Kein Stich',
];

for (const name of GAMES) {
  test(`${name} starts against a bot with the settings its lobby opens with`, async ({ page }) => {
    await openLobby(page, name);
    await startTable(page);
    await expectToSee(page, name);
  });
}

test('the game is drawn, not just announced to screen readers', async ({ page }) => {
  await expectDrawn(page);
  await openLobby(page, 'Hearts');
  await startTable(page);
  await expectDrawn(page);
});

test('a match goes on after the page is reloaded', async ({ page }) => {
  // A saved match isn't lost, so the browser has nothing to ask.
  page.on('dialog', (dialog) => { problems.push(`asked: ${dialog.type()}`); dialog.accept(); });
  await openLobby(page, 'Speed / Spit');
  await startTable(page);
  // Only the player's own cards: the bot plays on to the piles until the page has gone.
  const cards = async () => (await hand(page, 'Player')).map((c) => c.text);
  await expect.poll(async () => (await cards()).length).toBeGreaterThan(3);
  const before = await cards();

  await page.reload();
  await expectToSee(page, 'Continue Playing', { timeout: 30_000 });
  await press(page, 'Resume');
  await expectToSee(page, LEAVE);
  await expect.poll(cards).toEqual(before);
});

test('leaving a match keeps it, and removing it from the Play tab forgets it', async ({ page }) => {
  await openLobby(page, 'Hearts');
  await startTable(page);
  await press(page, 'Pause and exit match');
  // Leaving goes back to the lobby, and from there to the list the game was picked from.
  await press(page, 'Back');
  await press(page, 'Play');
  await expectToSee(page, 'Continue Playing');
  await press(page, 'Options for Hearts');
  await press(page, 'Remove unfinished game');
  await press(page, 'Remove');
  await expect.poll(async () => (await find(page, 'Continue Playing')).length).toBe(0);
  await page.reload();
  await expectToSee(page, 'Host table', { timeout: 30_000 });
  expect(await find(page, 'Continue Playing')).toEqual([]);
});

test('a shared screen still hides the next hand after a reload', async ({ page }) => {
  await openLobby(page, 'Gin Rummy');
  await press(page, 'Player 2: Bot');
  await press(page, 'Human');
  // While the menu fades out it still takes the clicks.
  await page.waitForTimeout(500);
  // The first hand isn't for whoever started the table either.
  await press(page, 'Start Table');
  await expectToSee(page, 'Pass the Device');
  expect(await find(page, CARD)).toEqual([]);
  await press(page, /Show My Hand$/);
  await expectToSee(page, CARD);
  await press(page, 'Pass');
  await expectToSee(page, 'Pass the Device');
  await page.reload();
  await expectToSee(page, 'Continue Playing', { timeout: 30_000 });
  await press(page, 'Resume');
  await expectToSee(page, 'Pass the Device');
  expect(await find(page, CARD)).toEqual([]);
});

test('a game searched for by name comes first', async ({ page }) => {
  await search(page, 'Speed');
  await expect.poll(async () => (await listedGames(page))[0]).toBe('Speed / Spit');
});

test('a game in a list is read out with its name', async ({ page }) => {
  await search(page, 'Hearts');
  await expectToSee(page, readOut('Hearts'));
});

test('a menu is read out with its choice', async ({ page }) => {
  const menu = (choice) => page.getByRole('menu', { name: `Sort: ${choice}`, exact: true });
  const chosen = (choice) => page.getByRole('radio', { name: choice, exact: true, checked: true });
  await press(page, 'Browse');
  await expect(menu('Popular')).toHaveCount(1);
  await press(page, 'Sort: Popular');
  await expect(chosen('Popular')).toHaveCount(1);
  await expect(page.getByRole('radio', { name: 'Shortest', exact: true, checked: false })).toHaveCount(1);
  await press(page, 'Shortest');
  await expect(menu('Shortest')).toHaveCount(1);
  // While the menu fades out it still takes the clicks.
  await page.waitForTimeout(500);
  await press(page, 'Sort: Shortest');
  await expect(chosen('Shortest')).toHaveCount(1);
  await expect(chosen('Popular')).toHaveCount(0);
});

test('a choice with its options side by side is read out with the one that is on', async ({ page }) => {
  await press(page, 'Settings');
  await expect(page.getByRole('radio', { name: 'Normal', exact: true, checked: true })).toHaveCount(1);
  await expect(page.getByRole('radio', { name: 'Fast', exact: true, checked: false })).toHaveCount(1);
});

test('a filter button is read out as on or off', async ({ page }) => {
  const filter = (name, checked) => page.getByRole('checkbox', { name, exact: true, checked });
  // The glossary's row can be below the edge of the page.
  await page.mouse.move(400, 600);
  await page.mouse.wheel(0, 2000);
  await click(page, (await settled(page, 'Card Game Glossary')).pop());
  await expect(filter(/^All \(\d+\)$/, true)).toHaveCount(1);
  await expect(filter('Trick-Taking', false)).toHaveCount(1);
  await press(page, 'Trick-Taking');
  await expect(filter('Trick-Taking', true)).toHaveCount(1);
  await expect(filter(/^All \(\d+\)$/, false)).toHaveCount(1);
});

/** The cards in the hand that are read out as not playable yet. */
const unplayable = (page) => page.getByRole('button', { name: / of (Clubs|Diamonds|Hearts|Spades), Not playable this turn$/ });

test("a card that can't be played yet is read out as such", async ({ page }) => {
  // In gin rummy nothing can be thrown away before drawing.
  await openLobby(page, 'Gin Rummy');
  await startTable(page);
  await expect(unplayable(page)).toHaveCount(10);
  await expect(page.getByRole('checkbox', { name: / of / })).toHaveCount(0);
});

// Go Fish shows its hand as one stack for each rank.
for (const name of ['Hearts', 'Go Fish (Books)']) {
  test(`a card in the hand is read out as selected in ${name}`, async ({ page }) => {
    await openLobby(page, name);
    await startTable(page);
    const cards = (checked) => page.getByRole('checkbox', { name: / of (Clubs|Diamonds|Hearts|Spades)$/, checked });
    // The others may play first. A card that can't be played yet has nothing to turn on.
    await expect(cards(false)).not.toHaveCount(0, { timeout: 30_000 });
    await expect(unplayable(page)).toHaveCount(0);
    await expect(cards(true)).toHaveCount(0);
    const card = await cards(false).first().boundingBox();
    await click(page, card);
    await expect(cards(true)).toHaveCount(1);
    await click(page, card);
    await expect(cards(true)).toHaveCount(0);
  });
}

test('letters typed fast on a busy computer stay in order', async ({ page }) => {
  await press(page, 'Browse');
  await click(page, (await settled(page, /^Search/)).pop());
  await page.waitForTimeout(500);
  // Every frame takes long, as when the list of games is slow to change.
  await page.evaluate(() => {
    const busy = () => {
      const end = performance.now() + 25;
      while (performance.now() < end);
      requestAnimationFrame(busy);
    };
    busy();
  });
  // No game is called this, so only the search field can say it.
  const text = 'the quick brown fox';
  // Again in the emptied field, because browsers leave a line break in it.
  for (let round = 1; round <= 3; round++) {
    for (const key of text) {
      await page.keyboard.press(key === ' ' ? 'Space' : key);
      await page.waitForTimeout(25);
    }
    await expectToSee(page, text);
    for (let i = 0; i <= text.length; i++) await page.keyboard.press('Backspace');
    await expectToSee(page, /^Search/);
  }
});

test('a hand of thirteen fits a laptop screen', async ({ page }) => {
  await openLobby(page, 'Hearts');
  await startTable(page);
  const cards = () => hand(page, 'Player');
  await expect.poll(async () => (await cards()).length).toBe(13);
  for (const card of await cards()) {
    expect(card.x, card.text).toBeGreaterThanOrEqual(0);
    expect(card.x + card.width, card.text).toBeLessThanOrEqual(1280);
  }
});
