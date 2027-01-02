const { test, expect } = require('@playwright/test');
const { CARD, find, press, settled, expectToSee, openHome, openLobby } = require('./game');

/** Seats people on the first [humans] chairs, all of them at this screen, and starts the table. */
async function startSplitTable(page, humans) {
  for (let seat = 2; seat <= humans; seat++) {
    await press(page, `Player ${seat}: Bot`);
    await settled(page, 'Human');
    await press(page, 'Human');
    await settled(page, `Player ${seat}: Human`);
  }
  // Everybody at this screen has to share it in the same way.
  for (let more = humans; more > 0; more--) {
    const other = (await settled(page, /^Connection: /)).find((connection) => !/Split Table/.test(connection.text));
    if (!other) break;
    await page.mouse.click(other.x + other.width / 2, other.y + other.height / 2);
    await settled(page, /^Local: Split Table/);
    await press(page, /^Local: Split Table/);
    // A press on its way out would close the list and nothing else.
    await expect.poll(async () => (await find(page, /^Local: Split Table/)).length, { message: 'the list of connections closed' }).toBe(0);
  }
  await press(page, 'Start Table');
  await expectToSee(page, 'Pause and exit');
}

test('two people on one screen each have the buttons of their own side', async ({ page }) => {
  await openHome(page);
  await openLobby(page, 'Spy Swap (6-Packet Quartet Race)');
  await startSplitTable(page, 2);
  // Six packets each, and nothing from another game, such as a card to flip.
  await expect.poll(async () => (await find(page, /^Packet \d$/)).length).toBe(12);
  expect(await find(page, 'Flip Card')).toEqual([]);
  // The Player at the bottom opens their first packet, and the other still has the choice of all six.
  const mine = (await find(page, 'Packet 1')).sort((a, b) => a.y - b.y).pop();
  await page.mouse.click(mine.x + mine.width / 2, mine.y + mine.height / 2);
  await expect.poll(async () => (await find(page, /^Packet \d$/)).length).toBe(11);
  const [theirs] = await find(page, 'Packet 1');
  expect(theirs.y).toBeLessThan(mine.y);
  await expect.poll(async () => (await find(page, CARD)).filter((card) => card.y > page.viewportSize().height * 0.6).length).toBe(4);
});

test('four people around one screen all have a side of it, with computers at the table too', async ({ page }) => {
  const unfolded = { width: 790, height: 650 };
  // High enough for the whole lobby.
  await page.setViewportSize({ width: 1280, height: 1400 });
  await openHome(page);
  await openLobby(page, 'Nertz / Racing Patience');
  await press(page, 'More players');
  await settled(page, 'Player 5: Bot');
  await startSplitTable(page, 4);
  await page.setViewportSize(unfolded);
  const peek = await settled(page, 'Peek');
  expect(peek.length).toBe(4);
  const stock = await find(page, 'Turn the next stock card');
  expect(stock.length).toBe(4);
  const cards = await find(page, 'Face-down card');
  expect(cards.length).toBeGreaterThanOrEqual(16);
  // Where a place is turned, its parts are told by the corner they start from and not by the box they fill.
  for (const part of [...peek, ...stock]) {
    expect(part.x, part.text).toBeGreaterThanOrEqual(0);
    expect(part.y, part.text).toBeGreaterThanOrEqual(0);
    expect(part.x, part.text).toBeLessThanOrEqual(unfolded.width);
    expect(part.y, part.text).toBeLessThanOrEqual(unfolded.height);
  }
});

test('a hand that lies face down is not given away by a button', async ({ page }) => {
  await page.setViewportSize({ width: 1280, height: 1400 });
  await openHome(page);
  await openLobby(page, 'Hearts');
  await startSplitTable(page, 4);
  await settled(page, 'Peek');
  // The first move at Hearts is to pass three cards, and a button offers three by name.
  const offer = /^Pass .*[♠♥♦♣]/;
  expect(await find(page, offer)).toEqual([]);
  // Whoever passes first may sit across the table, where a button is told by the corner it starts from.
  for (const turned of [1, -1]) for (const peek of await find(page, 'Peek')) {
    await page.mouse.click(peek.x + turned * peek.width / 2, peek.y + turned * peek.height / 2);
  }
  await expectToSee(page, offer);
});

test('two people at Gin Rummy see only the hand they peek at', async ({ page }) => {
  await page.setViewportSize({ width: 1280, height: 1400 });
  await openHome(page);
  await openLobby(page, 'Gin Rummy');
  await startSplitTable(page, 2);
  expect((await settled(page, 'Peek')).length).toBe(2);
  expect((await find(page, 'Face-down card')).length).toBeGreaterThanOrEqual(20);
  // The points left in a hand say almost as much as its cards.
  expect(await find(page, /Left in your hand/)).toEqual([]);
  // The Player at the bottom looks, and the other's cards stay as they are.
  const mine = (await find(page, 'Peek')).sort((a, b) => a.y - b.y).pop();
  await page.mouse.click(mine.x + mine.width / 2, mine.y + mine.height / 2);
  await expect.poll(async () => (await find(page, CARD)).filter((card) => card.y > mine.y).length).toBe(10);
  expect((await find(page, 'Face-down card')).length).toBeGreaterThanOrEqual(10);
  expect((await find(page, /Left in your hand/)).length).toBe(1);
  await press(page, 'Hide');
  await expect.poll(async () => (await find(page, CARD)).filter((card) => card.y > mine.y).length).toBe(0);
});

test('asking in Go Fish waits for a peek, since it names the ranks of a hand', async ({ page }) => {
  await page.setViewportSize({ width: 1280, height: 1400 });
  await openHome(page);
  await openLobby(page, 'Go Fish (Books)');
  await startSplitTable(page, 2);
  expect((await settled(page, 'Peek')).length).toBe(2);
  expect(await find(page, /^Ask for/)).toEqual([]);
  const mine = (await find(page, 'Peek')).sort((a, b) => a.y - b.y).pop();
  await page.mouse.click(mine.x + mine.width / 2, mine.y + mine.height / 2);
  // Cards of one rank lie in a stack here, so there can be fewer to see than the seven dealt.
  await expect.poll(async () => (await find(page, CARD)).filter((card) => card.y > mine.y).length).toBeGreaterThan(0);
  // Whoever's turn it is, only the hand that is open may be asked from.
  const asks = await find(page, /^Ask for/);
  expect(asks.filter((ask) => ask.y < mine.y)).toEqual([]);
});

/** Presses a part of one side of the table. The side across is turned, and its parts are told by the corner they start from. */
async function pressOnSide(page, part, turned) {
  const towards = turned ? -1 : 1;
  await page.mouse.click(part.x + (towards * part.width) / 2, part.y + (towards * part.height) / 2);
}

test('a card at Golf that nobody has seen yet can be turned up', async ({ page }) => {
  await page.setViewportSize({ width: 1280, height: 1400 });
  await openHome(page);
  await openLobby(page, 'Six-Card Golf (2×3 Classic)');
  await startSplitTable(page, 2);
  await expect.poll(async () => (await find(page, 'Face-down card')).length).toBe(12);
  // Whoever begins turns up the first card of their own side; the other press does nothing.
  const backs = (await find(page, 'Face-down card')).sort((a, b) => a.y - b.y);
  await pressOnSide(page, backs[0], true);
  await pressOnSide(page, backs[11], false);
  await expect.poll(async () => (await find(page, 'Face-down card')).length).toBe(11);
});

test('cards that are played together are picked first', async ({ page }) => {
  await page.setViewportSize({ width: 1280, height: 1400 });
  await openHome(page);
  await openLobby(page, 'Classic Rummy & Rummy 500');
  await startSplitTable(page, 2);
  for (const turned of [true, false]) {
    const peeks = (await settled(page, 'Peek')).sort((a, b) => a.y - b.y);
    const side = turned ? peeks[0] : peeks[peeks.length - 1];
    await pressOnSide(page, side, turned);
    await settled(page, 'Hide');
  }
  // The one across begins.
  await pressOnSide(page, (await settled(page, /^Draw from the stock/))[0], true);
  await expectToSee(page, 'Meld / Discard');
  // One press picks a card, and only the button plays it.
  const hands = (await find(page, CARD)).length;
  const play = (await find(page, 'Meld / Discard')).pop();
  const mine = (await find(page, CARD)).filter((card) => Math.abs(card.y - play.y) < 260).sort((a, b) => a.x - b.x);
  for (const card of mine.slice(0, 2)) await pressOnSide(page, card, true);
  await expectToSee(page, 'Meld / Discard (2)');
  expect((await find(page, CARD)).length).toBe(hands);
});
