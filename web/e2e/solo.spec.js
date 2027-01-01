const { test, expect } = require('@playwright/test');
const { CARD, LEAVE, spoken, find, settled, expectToSee, press, openHome, openLobby, startTable, hand, makeMove, playDeal } = require('./game');

const UNDO = 'Undo last move';
const HINT = 'Coach Hint';
const COACH = /^Coach suggests: Pass \S+ \S+ \S+$/;
/** The button that gives away three cards at Hearts. It names them. */
const PASS = /^Pass \S+ \S+ \S+$/;

let problems;
test.beforeEach(async ({ page }) => {
  problems = [];
  page.on('pageerror', (error) => problems.push(error.message));
  await openHome(page);
});
test.afterEach(() => expect(problems).toEqual([]));

const expectGone = (page, wanted) => expect.poll(async () => (await find(page, wanted)).length, { message: `"${wanted}" gone` }).toBe(0);
const cards = async (page) => (await hand(page, 'Player')).map((card) => card.text);

/** Passes three cards at Hearts, which is every Player's first move. */
async function passCards(page) {
  await expectToSee(page, PASS);
  await makeMove(page, [PASS]);
  await expectGone(page, PASS);
}

test('undo takes back the last move, also in the saved match', async ({ page }) => {
  await openLobby(page, 'Hearts');
  await startTable(page);
  await expectToSee(page, PASS);
  await expect.poll(async () => (await cards(page)).length).toBe(13);
  const before = await cards(page);
  // Nothing to take back yet.
  expect(await find(page, UNDO)).toEqual([]);

  await passCards(page);
  await expect.poll(() => cards(page)).not.toEqual(before);
  await press(page, UNDO);
  await expectToSee(page, PASS);
  await expect.poll(() => cards(page)).toEqual(before);
  await expectGone(page, UNDO);

  await page.reload();
  await expectToSee(page, 'Continue Playing', { timeout: 30_000 });
  await press(page, 'Resume');
  await expectToSee(page, PASS);
  await expect.poll(() => cards(page)).toEqual(before);

  // The game goes on from there, and the new move can be taken back too.
  await passCards(page);
  await expectToSee(page, UNDO);
});

test('a hint shows when asked for, until it is closed or the player moves', async ({ page }) => {
  await openLobby(page, 'Hearts');
  await startTable(page);
  await expectToSee(page, PASS);
  expect(await find(page, COACH)).toEqual([]);

  await press(page, HINT);
  await expectToSee(page, COACH);
  // It names one of the moves the table offers.
  const [hint] = await find(page, COACH);
  expect((await find(page, PASS)).map((button) => button.text)).toContain(hint.text.replace('Coach suggests: ', ''));
  await press(page, COACH);
  await expectGone(page, COACH);

  await press(page, HINT);
  await expectToSee(page, COACH);
  await passCards(page);
  await expectGone(page, COACH);
});

test('each button at Booray does what it says', async ({ page }) => {
  // Keeping all cards is offered beside changing the poor ones, and a table that shows both must go on working.
  const CHANGE = /^Stay and change \d cards$/;
  // About one hand in eighty has no poor cards to change: then deal at another table.
  for (let tables = 0; tables < 3; tables++) {
    if (tables) await openHome(page);
    await openLobby(page, 'Booray (Bourré)');
    await startTable(page);
    await expect.poll(async () => (await cards(page)).length).toBe(5);
    await expectToSee(page, 'Stay and keep all cards');
    if ((await find(page, CHANGE)).length) break;
  }
  await expectToSee(page, CHANGE);
  const before = await cards(page);
  const [button] = await find(page, CHANGE);
  const changed = Number(button.text.match(/\d/)[0]);
  await makeMove(page, [CHANGE]);
  await expectGone(page, CHANGE);
  await expect.poll(async () => {
    const after = await cards(page);
    return before.filter((card) => !after.includes(card)).length;
  }, { message: 'cards changed' }).toBe(changed);
});

test('a card drawn from the stock joins the hand on the screen', async ({ page }) => {
  await openLobby(page, 'Crazy Eights / Mau-Mau');
  await startTable(page);
  const DRAW = 'Draw from the stock';
  // Cards that skip a turn or turn the order around can keep the others playing for several rounds first.
  await expectToSee(page, DRAW, { timeout: 30_000 });
  await expect.poll(async () => (await cards(page)).length).toBeGreaterThan(3);
  const before = await cards(page);
  await makeMove(page, [DRAW]);
  await expect.poll(async () => (await cards(page)).length, { message: 'cards in the hand' }).toBeGreaterThan(before.length);
  expect(await cards(page)).toEqual(expect.arrayContaining(before));
});

test('Baccarat shows both hands once the bets are in, until the next deal', async ({ page }) => {
  await openLobby(page, 'Baccarat (Punto Banco)');
  await startTable(page);
  await expectToSee(page, /to bet · The cards come after the bets$/);
  expect(await find(page, CARD)).toEqual([]);
  const next = 'Start Deal #2';
  await expect.poll(async () => {
    if ((await find(page, next)).length) return true;
    await makeMove(page, ['Bet on Player', 'Bet 10']);
    return false;
  }, { message: 'the end of the deal', timeout: 30_000, intervals: [400] }).toBe(true);
  await expectToSee(page, /^Player: \d$/);
  await expectToSee(page, /^Banker: \d$/);
  // Read out with the rest of the line, from the name to the chips.
  await expectToSee(page, /Bet 10 on Player/);
  const shown = (await find(page, CARD)).length;
  expect(shown).toBeGreaterThanOrEqual(4);
  expect(shown).toBeLessThanOrEqual(6);
  // Nothing takes them away before the player goes on.
  await page.waitForTimeout(3000);
  expect((await find(page, CARD)).length).toBe(shown);
});

test('the skill chosen for AI players stays for the next table', async ({ page }) => {
  await openLobby(page, 'Hearts');
  await expectToSee(page, 'AI skill: 6');
  await press(page, 'Harder AI');
  await expectToSee(page, 'AI skill: 7');
  await press(page, 'Easier AI');
  await press(page, 'Easier AI');
  await expectToSee(page, 'AI skill: 5');
  await startTable(page);
  await expectToSee(page, PASS);

  await openHome(page);
  await openLobby(page, 'Hearts');
  await expectToSee(page, 'AI skill: 5');
});

test("the buttons over the table don't cover each other on a small phone", async ({ page }) => {
  test.setTimeout(120_000);
  await openLobby(page, 'Blackjack (21)');
  await startTable(page);
  // The scorecard's button comes with the first Deal's scores, and Undo with a move in the next one.
  await playDeal(page, 1);
  await expect.poll(async () => {
    if ((await find(page, UNDO)).length) return true;
    await makeMove(page, [/^Start Deal #\d+$/, 'Bet 10']);
    return false;
  }, { message: 'a move to take back', timeout: 30_000, intervals: [400] }).toBe(true);

  // Games whose hand can be sorted have one more button, and are as crowded on a phone 360 wide.
  await page.setViewportSize({ width: 320, height: 640 });
  const buttons = async () => (await spoken(page))
    .filter((e) => e.y < 64 && e.width <= 56 && e.height <= 56)
    .map((e) => ({ text: e.text, middle: e.x + e.width / 2 }))
    .sort((a, b) => a.middle - b.middle);
  await expect.poll(async () => (await buttons()).every((b) => b.middle < 320), { message: 'the narrow table' }).toBe(true);
  const row = await buttons();
  expect(row[0].text).toMatch(LEAVE);
  expect(row.map((b) => b.text)).toEqual(expect.arrayContaining([HINT, UNDO]));
  for (let i = 1; i < row.length; i++) {
    expect(row[i].middle - row[i - 1].middle, `${row[i - 1].text} and ${row[i].text}`).toBeGreaterThan(36);
  }
});

test('on a phone the buttons stay above the hand, and the score bar on two lines', async ({ page }) => {
  const phone = { width: 412, height: 800 };
  const desktop = page.viewportSize();
  const DRAW = 'Draw from the stock';
  await openLobby(page, 'Trash / Garbage (10-Card Flip Race)');
  await startTable(page);
  await page.setViewportSize(phone);
  // Three other Players lay out ten cards each above it.
  await expectToSee(page, DRAW, { timeout: 30_000 });
  const [heading] = await settled(page, /^Player \(10\)/);
  const [button] = await settled(page, DRAW);
  expect(button.y).toBeGreaterThan(0);
  expect(button.y + button.height).toBeLessThanOrEqual(heading.y);
  await makeMove(page, [DRAW]);
  await expectGone(page, DRAW);

  await page.setViewportSize(desktop);
  await openHome(page);
  await openLobby(page, 'Euchre');
  await startTable(page);
  await page.setViewportSize(phone);
  const [target] = await settled(page, 'Target 10');
  expect(target.width).toBeGreaterThan(target.height);
});
