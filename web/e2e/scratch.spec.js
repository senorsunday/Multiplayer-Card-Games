const { test } = require('@playwright/test');
const { spoken, find, press, openHome, openLobby, startTable } = require('./game');
const dump = async (page, what) => {
  const all = await spoken(page);
  console.log(`## ${what}: ` + all.map((e) => `${e.text}@${Math.round(e.x)},${Math.round(e.y)},${Math.round(e.width)}x${Math.round(e.height)}`).join(' | '));
};
for (const game of ['Blackjack (21)', 'Speed / Spit', 'War']) {
  test(`scratch ${game}`, async ({ page }) => {
    test.setTimeout(100_000);
    page.on('pageerror', (e) => console.log('## pageerror ' + e.message));
    page.on('console', (m) => console.log('## console ' + m.text().slice(0, 500)));
    await openHome(page);
    try { await openLobby(page, game); } catch (e) { console.log(`## no lobby ${game}`); return; }
    await startTable(page);
    for (let i = 0; i < 9; i++) {
      await dump(page, `${game} step ${i}`);
      const moves = game.startsWith('Black') ? ['Bet 10', 'Stand', 'No insurance'] : [];
      for (const move of moves) if ((await find(page, move)).length) { await press(page, move); console.log(`## pressed ${move}`); break; }
      await page.waitForTimeout(2500);
    }
    console.log('## storage ' + await page.evaluate(() => Object.entries(localStorage).map(([k, v]) => `${k}:${v.length}`).join(' ')));
    await page.reload();
    await page.waitForTimeout(8000);
    await press(page, 'Settings');
    await page.waitForTimeout(1500);
    await dump(page, `${game} settings top`);
    await page.mouse.move(700, 400);
    for (let i = 0; i < 9; i++) { await page.mouse.wheel(0, 500); await page.waitForTimeout(500); await dump(page, `${game} settings ${i}`); }
  });
}
