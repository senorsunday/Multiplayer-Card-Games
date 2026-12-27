// Drives the game the way a player does. The page is drawn on a canvas, so tests find things through the
// elements Compose keeps for screen readers and click where they are.
const { expect } = require('@playwright/test');

/** The button that leaves a table: whether it says "pause" depends on the game being saved. */
const LEAVE = /^(Pause and exit match|Leave table)$/;

/** A face-up card. */
const CARD = /^\S+ of (Clubs|Diamonds|Hearts|Spades)$/;

/**
 * What the page tells screen readers, in order: each element's text and its box. A card goes by its name
 * alone, because whether it can be played changes with the turn.
 */
function spoken(page) {
  return page.evaluate(() => {
    const found = [];
    const walk = (root) => {
      for (const element of root.querySelectorAll('*')) {
        if (element.shadowRoot) walk(element.shadowRoot);
        if (['STYLE', 'SCRIPT', 'NOSCRIPT'].includes(element.tagName)) continue;
        const own = [...element.childNodes].filter((n) => n.nodeType === Node.TEXT_NODE).map((n) => n.data).join('');
        const text = (element.getAttribute('aria-label') || own).trim().replace(/, Not playable this turn$/, '');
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

const click = (page, box) => page.mouse.click(box.x + box.width / 2, box.y + box.height / 2);

/** Clicks the last match: a button's label comes after headings with the same words. */
async function press(page, wanted) {
  await expectToSee(page, wanted);
  await click(page, (await find(page, wanted)).pop());
}

/** What says [wanted], once it has stopped moving, as in a sheet that slides in: clicks on its way are lost. */
async function settled(page, wanted) {
  let found = [];
  await expect.poll(async () => {
    const before = JSON.stringify(found);
    found = await find(page, wanted);
    return found.length > 0 && JSON.stringify(found) === before;
  }, { message: `"${wanted}" in place`, intervals: [300] }).toBe(true);
  return found;
}

async function openHome(page) {
  await page.goto('/');
  await expectToSee(page, 'Browse', { timeout: 30_000 });
}

/**
 * Fails when the page is blank. Screen readers are told what is there even when none of it is drawn, as
 * happened on iPhones with Safari 27.2, so this looks at the picture itself: text alone has many shades.
 */
async function expectDrawn(page) {
  const shades = async () => {
    const png = (await page.screenshot()).toString('base64');
    return page.evaluate(async (data) => {
      const image = new Image();
      image.src = `data:image/png;base64,${data}`;
      await image.decode();
      const canvas = Object.assign(document.createElement('canvas'), { width: image.width, height: image.height });
      const context = canvas.getContext('2d');
      context.drawImage(image, 0, 0);
      return new Set(new Uint32Array(context.getImageData(0, 0, image.width, image.height).data.buffer)).size;
    }, png);
  };
  await expect.poll(shades, { message: 'colours on the page' }).toBeGreaterThan(100);
}

/** Replaces [held], what the field labelled [label] already holds, with [text]. */
async function type(page, label, text, held = '') {
  let field = (await settled(page, label)).pop();
  const holds = async () => (await find(page, text)).some((e) => Math.abs(e.y - field.y) < 30);
  // On a busy machine the first letters can go missing: then type it all again.
  for (let attempt = 1, extra = held.length; attempt <= 3; attempt++, extra = text.length + 1) {
    // The field can move when what it finds changes. It says its label only while it's empty, but keeps its size.
    const sameSize = (e) => e.x === field.x && e.width === field.width && e.height === field.height;
    field = (await find(page, label)).pop() || (await spoken(page)).find(sameSize) || field;
    await click(page, field);
    // The field takes a moment to get the keyboard; keys typed before that are lost.
    await page.waitForTimeout(500);
    await page.keyboard.press('End');
    for (let i = 0; i < extra; i++) await page.keyboard.press('Backspace');
    // About as fast as a person types.
    await page.keyboard.type(text, { delay: 120 });
    for (let checks = 0; checks < 20; checks++) {
      if (await holds()) return;
      await page.waitForTimeout(100);
    }
  }
  throw new Error(`The field "${label}" didn't take "${text}"`);
}

async function search(page, name) {
  await press(page, 'Browse');
  await expectToSee(page, /^Showing \d+ of/);
  await type(page, /^Search/, name);
  await expectToSee(page, name);
}

/** The names of the games listed, in reading order, from their "Save … to favorites" buttons. */
async function listedGames(page) {
  const stars = await find(page, /^Save .+ to favorites$/);
  // Two games side by side are on one line even when one card is a little taller.
  stars.sort((a, b) => (Math.abs(a.y - b.y) < 20 ? a.x - b.x : a.y - b.y));
  return stars.map((star) => star.text.match(/^Save (.+) to favorites$/)[1]);
}

/** How the game called [name] is read out in a list: all that its card says, from its family to its balance. */
const readOut = (name) => new RegExp(`\\n${name.replace(/[^\w\s]/g, '\\$&')}\\n[^]*Luck \\d+ of 10`);

/** Opens the lobby of the game called [name]. */
async function openLobby(page, name) {
  await search(page, name);
  // The best match for a full name is first, once the list has followed the search field.
  await expect.poll(async () => (await listedGames(page))[0], { message: 'the first game listed' }).toBe(name);
  const [star] = await settled(page, `Save ${name} to favorites`);
  await page.mouse.click(star.x - 220, star.y + star.height / 2);
  await expectToSee(page, 'Start Table');
}

async function startTable(page) {
  await press(page, 'Start Table');
  await expectToSee(page, LEAVE);
}

/** Makes every page of [context] use the tests' own relay instead of the public one. */
async function useTestRelay(context) {
  await context.addInitScript(() => localStorage.setItem('mcg.relayUrl.v1', 'ws://localhost:8090/ws'));
}

/** Hosts the game called [name] from the Play tab, and returns the room code to share. */
async function hostTable(page, name) {
  await press(page, 'Host table');
  // The list slides up from the bottom. On a busy machine it can seem to stop on the way.
  await expect.poll(async () => (await find(page, 'Choose a game to host')).some((title) => title.y < 100), { message: 'the list of games all the way up' }).toBe(true);
  await type(page, /^Search/, name);
  const [game] = await settled(page, readOut(name));
  await click(page, game);
  await expectToSee(page, name);
  await startTable(page);
  await expectToSee(page, /^Room code \S+$/);
  const [heading] = await find(page, /^Room code \S+$/);
  await press(page, 'Close');
  return heading.text.split(' ').pop();
}

/** Joins the table in room [code] from the Join tab, as a player called [name]. */
async function joinRoom(page, code, name) {
  await press(page, 'Join');
  await expectToSee(page, 'Join a table');
  await type(page, 'Your name', name, 'Player');
  await type(page, 'Room code', code);
  await press(page, 'Join');
  await expectToSee(page, LEAVE);
}

/** The cards in the hand of [player], whose screen this is: the ones under their name. */
async function hand(page, player) {
  const [heading] = await find(page, new RegExp(`^${player} \\(\\d+\\)`));
  return heading ? (await find(page, CARD)).filter((card) => card.y > heading.y) : [];
}

/**
 * Scrolls the table down, because its buttons can be partly under the player's hand. Screen readers are
 * told where they are either way, so a click there would land on the hand.
 */
async function showButtons(page) {
  await page.mouse.move(1000, 450);
  await page.mouse.wheel(0, 2000);
  await page.waitForTimeout(300);
}

/**
 * Presses the first of [moves] that the table offers, once it lies still: the table is laid out anew when a
 * Deal ends, and a click on a button's way lands on what is there now, such as the log, which then opens.
 */
async function makeMove(page, moves) {
  for (const move of moves) {
    if (!(await find(page, move)).length) continue;
    await showButtons(page);
    let before;
    for (let looks = 0; looks < 10; looks++) {
      const button = (await find(page, move)).pop();
      // It may have gone meanwhile, if the last click was slow to show.
      if (!button) return;
      if (before && button.x === before.x && button.y === before.y) {
        await click(page, button);
        return;
      }
      before = button;
      await page.waitForTimeout(300);
    }
    return;
  }
}

/** Starts blackjack Deal [number] if it's waiting to be, and plays it to its end the simple way: a bet, then stand. */
async function playDeal(page, number) {
  const next = `Start Deal #${number + 1}`;
  await expect.poll(async () => {
    if ((await find(page, next)).length) return true;
    // If this click gets lost, the next round clicks again.
    await makeMove(page, [`Start Deal #${number}`, 'Bet 10', 'Stand', 'No insurance']);
    return false;
  }, { message: `the end of Deal ${number}`, timeout: 30_000, intervals: [400] }).toBe(true);
}

module.exports = {
  CARD, LEAVE, spoken, find, click, expectToSee, expectDrawn, press, settled, type, openHome, search, listedGames, readOut, openLobby, startTable,
  useTestRelay, hostTable, joinRoom, hand, makeMove, playDeal,
};
