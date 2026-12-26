const { test, expect } = require('@playwright/test');
const { click, find, expectToSee, press, openHome, openLobby, startTable } = require('./game');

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

/** Starts blackjack Deal [number] if it's waiting to be, and plays it to its end the simple way: a bet, then stand. */
async function playDeal(page, number) {
  const next = `Start Deal #${number + 1}`;
  await expect.poll(async () => {
    if ((await find(page, next)).length) return true;
    if (process.env.SCRATCH) console.log('DEAL', number, Date.now() % 1000000, (await require('./game').spoken(page)).filter((e) => /Deal #|^(Bet|Stand|Hit|No ins|Take ins|Double|Split|Surr|Bet)/.test(e.text) || /\(\d+\)/.test(e.text)).map((e) => `${e.text.replace(/\n/g, '/')}@${Math.round(e.x)},${Math.round(e.y)}+${Math.round(e.height)}`).join(' | '));
    for (const move of [`Start Deal #${number}`, 'Bet 10', 'Stand', 'No insurance']) {
      if ((await find(page, move)).length) {
        await showButtons(page);
        // It may have gone meanwhile, if the last click was slow to show. If this one gets lost, the next round clicks again.
        const button = (await find(page, move)).pop();
        if (button) await click(page, button);
        break;
      }
    }
    return false;
  }, { message: `the end of Deal ${number}`, timeout: 30_000, intervals: [400] }).toBe(true);
}

/** Scrolls the page until [wanted] is in view, clear of the edges, and lies still: a click on its way is lost. */
async function bringIntoView(page, wanted) {
  await page.mouse.move(700, 400);
  let before;
  await expect.poll(async () => {
    const box = (await find(page, wanted)).pop();
    const still = !!box && box.y === before;
    before = box?.y;
    if (!still) return false;
    if (box.y > 80 && box.y + box.height < 720) return true;
    await page.mouse.wheel(0, box.y < 80 ? -250 : 250);
    return false;
  }, { message: `"${wanted}" in view`, timeout: 30_000, intervals: [300] }).toBe(true);
}

test('a match counts once however often it is left, and its deals can be replayed and cleared', async ({ page }) => {
  const problems = [];
  page.on('pageerror', (error) => problems.push(error.message));
  test.setTimeout(150_000);
  // On a busy machine the search field can miss a letter: then start over.
  await expect(async () => {
    await openHome(page);
    await openLobby(page, 'Blackjack (21)');
  }).toPass({ timeout: 60_000 });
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
  await expectToSee(page, 'Clear statistics and replays?');
  await page.waitForTimeout(500);
  await press(page, 'Clear');
  await expectToSee(page, 'Recorded Deal Replays: 0');
  expect(await page.evaluate(() => Object.keys(localStorage).filter((key) => /^mcg\.(stats|replay)\./.test(key)))).toEqual([]);
  // The saved match is not a record: it can still go on.
  expect(await page.evaluate(() => Object.keys(localStorage).filter((key) => key.startsWith('mcg.match.')).length)).toBe(1);
  await expectToSee(page, TITLE);
  expect(problems).toEqual([]);
});

test.afterEach(async ({ page }, info) => { if (info.status !== info.expectedStatus) await require('./game').dump(page, info.title); });
