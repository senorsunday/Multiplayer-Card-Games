const { test, expect } = require('@playwright/test');
const { find, expectToSee, press, openHome, openLobby, startTable } = require('./game');

const TITLE = 'Local Competitive Stats';

/**
 * Scrolls the table down, because its buttons can be partly under the player's hand. Screen readers are
 * told where they are either way, so a click there would land on the hand.
 */
async function showButtons(page) {
  await page.mouse.move(1000, 450);
  await page.mouse.wheel(0, 2000);
  await page.waitForTimeout(300);
}

/** Plays blackjack Deal [number] to its end the simple way: a bet, then stand. */
async function playDeal(page, number) {
  const next = `Start Deal #${number + 1}`;
  await expect.poll(async () => {
    if ((await find(page, next)).length) return true;
    for (const move of ['Bet 10', 'Stand', 'No insurance']) {
      if ((await find(page, move)).length) {
        await showButtons(page);
        await press(page, move);
        break;
      }
    }
    return false;
  }, { message: `the end of Deal ${number}`, timeout: 30_000, intervals: [400] }).toBe(true);
}

/** Scrolls the page until [wanted] is in view, clear of the edges. */
async function bringIntoView(page, wanted) {
  await page.mouse.move(700, 400);
  await expect.poll(async () => {
    const box = (await find(page, wanted)).pop();
    if (box && box.y > 80 && box.y + box.height < 720) return true;
    await page.mouse.wheel(0, box && box.y < 80 ? -250 : 250);
    return false;
  }, { message: `"${wanted}" in view`, timeout: 20_000, intervals: [300] }).toBe(true);
}

test('a match counts once however often it is left, and its deals can be replayed and cleared', async ({ page }) => {
  const problems = [];
  page.on('pageerror', (error) => problems.push(error.message));
  await openHome(page);
  await openLobby(page, 'Blackjack (21)');
  await startTable(page);
  await playDeal(page, 1);

  // Closing the page right after the Deal loses nothing.
  await page.reload();
  await expectToSee(page, 'Continue Playing', { timeout: 30_000 });
  await press(page, 'Settings');
  await bringIntoView(page, 'Recorded Deal Replays: 1');
  await expectToSee(page, /: (1W-0L|0W-1L) \(1 Deals/);

  await press(page, 'Play');
  await press(page, 'Resume');
  await expectToSee(page, 'Start Deal #2');
  await showButtons(page);
  await press(page, 'Start Deal #2');
  await playDeal(page, 2);
  await press(page, 'Pause and exit match');
  await press(page, 'Settings');
  await bringIntoView(page, 'Recorded Deal Replays: 2');
  await expectToSee(page, /: (1W-0L|0W-1L) \(2 Deals/);

  await bringIntoView(page, 'Replay');
  await press(page, 'Replay');
  await expectToSee(page, /^Step 1 of \d+$/);
  await press(page, 'Close');

  await bringIntoView(page, 'Clear statistics and replays');
  await press(page, 'Clear statistics and replays');
  await press(page, 'Clear');
  await expectToSee(page, 'Recorded Deal Replays: 0');
  expect(await page.evaluate(() => Object.keys(localStorage).filter((key) => /^mcg\.(stats|replay)\./.test(key)))).toEqual([]);
  // The saved match is not a record: it can still go on.
  expect(await page.evaluate(() => Object.keys(localStorage).filter((key) => key.startsWith('mcg.match.')).length)).toBe(1);
  await expectToSee(page, TITLE);
  expect(problems).toEqual([]);
});
