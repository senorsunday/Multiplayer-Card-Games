const { test, expect } = require('@playwright/test');
const { find, expectToSee, press, settled, readOut, click, openHome, startTable, useTestRelay, hostTable, joinRoom } = require('./game');

const TITLE = /^It's your turn · /;

/**
 * Stands in for the browser's notifications and for a player who looks at another tab, because a test can
 * do neither for real. A hidden page is drawn no more, just as in a browser.
 */
function standIns() {
  let away = false;
  const waiting = [];
  window.shownAlerts = [];
  window.allAlerts = 0;
  class Alert {
    static permission = 'default';
    static requestPermission() {
      Alert.permission = 'granted';
      return Promise.resolve('granted');
    }
    constructor(title, options) {
      this.title = title;
      this.body = options.body;
      window.shownAlerts.push(this);
      window.allAlerts++;
    }
    close() { window.shownAlerts = window.shownAlerts.filter((alert) => alert !== this); }
  }
  Object.defineProperty(window, 'Notification', { configurable: true, value: Alert });
  Object.defineProperty(document, 'visibilityState', { configurable: true, get: () => (away ? 'hidden' : 'visible') });
  document.hasFocus = () => !away;
  const draw = window.requestAnimationFrame.bind(window);
  window.requestAnimationFrame = (callback) => (away ? waiting.push(callback) : draw(callback));
  window.look = (here) => {
    away = !here;
    if (here) waiting.splice(0).forEach((callback) => draw(callback));
    document.dispatchEvent(new Event('visibilitychange'));
    window.dispatchEvent(new Event(here ? 'focus' : 'blur'));
  };
}

const lookAway = (page) => page.evaluate(() => window.look(false));
const lookAgain = (page) => page.evaluate(() => window.look(true));
const alerts = (page) => page.evaluate(() => window.shownAlerts.map(({ title, body }) => ({ title, body })));

test.afterEach(async ({ browser }) => {
  for (const context of browser.contexts()) await context.close();
});

/** A page for each of two players, both in the engine being tested. */
async function twoPlayers(browser, { baseURL, viewport, locale }) {
  return Promise.all(['host', 'guest'].map(async () => {
    const context = await browser.newContext({ baseURL, viewport, locale });
    await useTestRelay(context);
    await context.addInitScript(standIns);
    const page = await context.newPage();
    await openHome(page);
    return page;
  }));
}

test('a player who looks away is alerted to their turn, once', async ({ browser, baseURL, viewport, locale }) => {
  const [host, guest] = await twoPlayers(browser, { baseURL, viewport, locale });
  await joinRoom(guest, await hostTable(host, 'Gin Rummy'), 'Robin');
  await expectToSee(host, /^Robin\s/);
  for (const page of [host, guest]) {
    await expectToSee(page, 'Turn on');
    // The table still moves into place around it, and a click on its way is lost. Then the next round clicks again.
    await expect(async () => {
      if ((await find(page, 'Turn on')).length) await click(page, (await settled(page, 'Turn on')).pop());
      await expect.poll(async () => (await find(page, 'Turn on')).length, { message: 'the offer gone', timeout: 2000 }).toBe(0);
    }).toPass({ timeout: 20_000 });
  }

  // Whoever didn't deal is asked about the first card, then the other.
  await expect.poll(async () => (await find(host, 'Pass')).length + (await find(guest, 'Pass')).length, { message: 'someone on turn' }).toBeGreaterThan(0);
  const hostStarts = (await find(host, 'Pass')).length > 0;
  const [first, second] = hostStarts ? [host, guest] : [guest, host];
  await lookAway(second);
  expect(await alerts(second)).toEqual([]);
  await press(first, 'Pass');
  await expect(second).toHaveTitle(TITLE);
  expect(await alerts(second)).toEqual([{ title: "It's your turn", body: 'Gin Rummy: the table is waiting for your move.' }]);

  await lookAgain(second);
  await expect(second).not.toHaveTitle(TITLE);
  expect(await alerts(second)).toEqual([]);

  // Leaving during a turn that they have seen is no reason for another one.
  await lookAway(second);
  await second.waitForTimeout(1500);
  expect(await second.evaluate(() => window.allAlerts)).toBe(1);
  expect(await first.evaluate(() => window.allAlerts)).toBe(0);
});

test('AI Players move on while the host looks away, until the host is on turn', async ({ browser, baseURL, viewport, locale }) => {
  const [host, guest] = await twoPlayers(browser, { baseURL, viewport, locale });
  // Everyone arranges their hand once, the host last.
  await press(host, 'Host table');
  await expect.poll(async () => (await find(host, 'Choose a game to host')).some((title) => title.y < 100), { message: 'the list of games all the way up' }).toBe(true);
  // With only one game left, the list gets short and its search field moves, so look for the game instead.
  const name = 'Kitti (Nine-Card Showdown)';
  await expect(async () => {
    await click(host, (await settled(host, /^Search/)).pop());
    await host.waitForTimeout(500);
    await host.keyboard.type('Kitti', { delay: 120 });
    await expectToSee(host, readOut(name), { timeout: 3000 });
  }).toPass({ timeout: 20_000 });
  await click(host, (await settled(host, readOut(name))).pop());
  await expectToSee(host, name);
  await startTable(host);
  await expectToSee(host, /^Room code \S+$/);
  const code = (await find(host, /^Room code \S+$/))[0].text.split(' ').pop();
  // An AI takes the last two Seats, which are at the end of the list.
  await host.mouse.move(640, 400);
  await host.mouse.wheel(0, 5000);
  for (const left of [2, 1]) {
    await settled(host, 'Let an AI hold the Seat');
    await press(host, 'Let an AI hold the Seat');
    await expect.poll(async () => (await find(host, 'Let an AI hold the Seat')).length, { message: 'Seats without an AI' }).toBe(left);
  }
  await press(host, 'Close');

  await joinRoom(guest, code, 'Robin');
  await expectToSee(guest, 'Arrange for me');
  await lookAway(host);
  await press(guest, 'Arrange for me');
  // No notifications here, because the host hasn't turned them on, but the tab's title says it anyway.
  await expect(host).toHaveTitle(TITLE);
  expect(await alerts(host)).toEqual([]);
  await lookAgain(host);
  await expectToSee(host, 'Arrange for me');
  await expect(host).not.toHaveTitle(TITLE);
});
