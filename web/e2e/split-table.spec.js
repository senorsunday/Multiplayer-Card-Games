const { test, expect } = require('@playwright/test');
const { CARD, find, press, settled, expectToSee, openHome, openLobby } = require('./game');

/** Seats people on the first [humans] chairs, all of them at this screen, and starts the table. */
async function startSplitTable(page, humans) {
  for (let seat = 2; seat <= humans; seat++) {
    await press(page, `Player ${seat}: Bot`);
    await settled(page, 'Human');
    await press(page, 'Human');
    await settled(page, `Player ${seat}: Human`);
    // The last choice of a connection is the one of the Player who sat down last.
    const connection = (await settled(page, /^Connection: /)).pop();
    if (/Split Table/.test(connection.text)) continue;
    await press(page, /^Connection: /);
    await settled(page, /^Local: Split Table/);
    await press(page, /^Local: Split Table/);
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
