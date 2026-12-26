// Drives the game the way a player does. The page is drawn on a canvas, so tests find things through the
// elements Compose keeps for screen readers and click where they are.
const { expect } = require('@playwright/test');

/** The button that leaves a table: whether it says "pause" depends on the game being saved. */
const LEAVE = /^(Pause and exit match|Leave table)$/;

/** What the page tells screen readers, in order: each element's text and its box. */
function spoken(page) {
  return page.evaluate(() => {
    const found = [];
    const walk = (root) => {
      for (const element of root.querySelectorAll('*')) {
        if (element.shadowRoot) walk(element.shadowRoot);
        if (['STYLE', 'SCRIPT', 'NOSCRIPT'].includes(element.tagName)) continue;
        const own = [...element.childNodes].filter((n) => n.nodeType === Node.TEXT_NODE).map((n) => n.data).join('');
        const text = (element.getAttribute('aria-label') || own).trim();
        const box = element.getBoundingClientRect();
        if (text && box.width && box.height) found.push({ text, x: box.x, y: box.y, width: box.width, height: box.height });
      }
    };
    walk(document);
    return found;
  });
}

const matches = (text, wanted) => (wanted instanceof RegExp ? wanted.test(text) : text === wanted);

async function find(page, wanted) {
  return (await spoken(page)).filter((e) => matches(e.text, wanted));
}

async function expectToSee(page, wanted, options) {
  await expect.poll(async () => (await find(page, wanted)).length, { message: `"${wanted}" on the page`, ...options }).toBeGreaterThan(0);
}

/** Clicks the last match: a button's label comes after headings with the same words. */
async function press(page, wanted) {
  await expectToSee(page, wanted);
  const target = (await find(page, wanted)).pop();
  await page.mouse.click(target.x + target.width / 2, target.y + target.height / 2);
}

async function openHome(page) {
  await page.goto('/');
  await expectToSee(page, 'Browse', { timeout: 30_000 });
}

async function search(page, name) {
  await press(page, 'Browse');
  await expectToSee(page, /^Showing \d+ of/);
  await press(page, /^Search/);
  // The field takes a moment to get the keyboard; keys typed before that are lost.
  await page.waitForTimeout(500);
  await page.keyboard.type(name, { delay: 40 });
  await expectToSee(page, name);
}

/** The names of the games listed, in reading order, from their "Save … to favorites" buttons. */
async function listedGames(page) {
  const stars = await find(page, /^Save .+ to favorites$/);
  // Two games side by side are on one line even when one card is a little taller.
  stars.sort((a, b) => (Math.abs(a.y - b.y) < 20 ? a.x - b.x : a.y - b.y));
  return stars.map((star) => star.text.match(/^Save (.+) to favorites$/)[1]);
}

/** Opens the lobby of the game called [name]. */
async function openLobby(page, name) {
  await search(page, name);
  // The best match for a full name is first, once the list has followed the search field.
  await expect.poll(async () => (await listedGames(page))[0], { message: 'the first game listed' }).toBe(name);
  const [star] = await find(page, `Save ${name} to favorites`);
  await page.mouse.click(star.x - 220, star.y + star.height / 2);
  await expectToSee(page, 'Start Table');
}

async function startTable(page) {
  await press(page, 'Start Table');
  await expectToSee(page, LEAVE);
}

module.exports = { LEAVE, spoken, find, expectToSee, press, openHome, search, listedGames, openLobby, startTable };
