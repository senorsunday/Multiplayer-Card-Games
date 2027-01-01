const { test, expect } = require('@playwright/test');
const { find, settled, expectToSee, openHome, openLobby, startTable, hand } = require('./game');

test('a phone held sideways shows the table, its buttons and the whole height of the hand', async ({ page }) => {
  const sideways = { width: 844, height: 390 };
  const desktop = page.viewportSize();
  await openHome(page);
  // The first move at Gin Rummy is a choice of two buttons on the table: about the first card, unless the computer took it.
  const move = /^(Pass|Draw from the stock)$/;
  await openLobby(page, 'Gin Rummy');
  await startTable(page);
  await expectToSee(page, move, { timeout: 15_000 });
  await page.setViewportSize(sideways);
  const [heading] = await settled(page, /^Player \(10\)/);
  const button = (await settled(page, move)).pop();
  const clear = (box) => box.x + box.width <= heading.x || box.y + box.height <= heading.y;
  expect(button.height, 'the height of the button').toBeGreaterThanOrEqual(40);
  expect(button.y + button.height, 'the end of the button').toBeLessThanOrEqual(sideways.height);
  expect(clear(button), 'the button is clear of the hand').toBe(true);
  for (const card of await hand(page, 'Player')) expect(card.y + card.height).toBeLessThanOrEqual(sideways.height);

  // At Cribbage nothing of the table was left.
  await page.setViewportSize(desktop);
  await openHome(page);
  await openLobby(page, 'Cribbage');
  await startTable(page);
  await page.setViewportSize(sideways);
  await settled(page, /^Player \(\d\)/);
  const [log] = await settled(page, /Log \(\d+\)$/);
  const [cribbage] = await find(page, /^Player \(\d\)/);
  expect(log.height, 'what happened last').toBeGreaterThanOrEqual(20);
  expect(log.x + log.width <= cribbage.x || log.y + log.height <= cribbage.y, 'it is clear of the hand').toBe(true);
});
