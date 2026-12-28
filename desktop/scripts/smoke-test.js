'use strict';

// Starts a packaged app and checks that the game really opens in it:
//   node scripts/smoke-test.js <path to the program> [screenshot.png]

const { spawn } = require('node:child_process');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { SITE_URL, FONT_ORIGIN } = require('../site');

const PORT = 9339;
// The app never answers a request it was handling when its graphics process stopped. Asking again works.
const ANSWER_MS = 10_000;
// Languages with letters that the game's own fonts lack.
const LANGUAGES = ['ar', 'hi', 'ja', 'ko', 'uk', 'yue', 'zh'];
const DEADLINE_MS = Number(process.env.SMOKE_DEADLINE_MS) || 90_000;

const [program, screenshot] = process.argv.slice(2);
if (!program) {
  console.error('usage: node scripts/smoke-test.js <program> [screenshot.png]');
  process.exit(2);
}

const wait = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

/** Repeats [attempt] until it returns something truthy. */
async function until(what, attempt) {
  const end = Date.now() + DEADLINE_MS;
  let last;
  while (Date.now() < end) {
    try {
      const value = await attempt();
      if (value) return value;
    } catch (error) {
      last = error;
    }
    await wait(500);
  }
  throw new Error(`Timed out waiting for ${what}${last ? `: ${last.message}` : ''}`);
}

async function connect(url) {
  const socket = new WebSocket(url);
  await new Promise((resolve, reject) => {
    socket.onopen = resolve;
    socket.onerror = () => reject(new Error('debugger connection failed'));
  });
  let next = 1;
  const pending = new Map();
  socket.onmessage = ({ data }) => {
    const { id, result, error } = JSON.parse(data);
    const waiter = pending.get(id);
    if (!waiter) return;
    pending.delete(id);
    if (error) waiter.reject(new Error(error.message));
    else waiter.resolve(result);
  };
  const send = (method, params = {}) => new Promise((resolve, reject) => {
    const id = next++;
    const timer = setTimeout(() => {
      pending.delete(id);
      reject(new Error(`no answer to ${method}`));
    }, ANSWER_MS);
    pending.set(id, {
      resolve: (result) => { clearTimeout(timer); resolve(result); },
      reject: (error) => { clearTimeout(timer); reject(error); },
    });
    socket.send(JSON.stringify({ id, method, params }));
  });
  const evaluate = async (expression) => {
    const { result, exceptionDetails } = await send('Runtime.evaluate', { expression, awaitPromise: true, returnByValue: true });
    if (exceptionDetails) throw new Error(exceptionDetails.exception?.description || exceptionDetails.text);
    return result.value;
  };
  return { send, evaluate };
}

function check(condition, message) {
  if (!condition) throw new Error(message);
  console.log(`ok: ${message}`);
}

/** Runs in the page: the fonts it has asked for so far, and which of those the app doesn't have. */
async function askedFonts(origin) {
  const asked = [...new Set(performance.getEntriesByType('resource').map((entry) => entry.name).filter((name) => name.startsWith(origin)))];
  const missing = [];
  for (const name of asked) if (!await fetch(name).then((response) => response.ok, () => false)) missing.push(name);
  return { asked: asked.length, missing };
}

/** Runs in the page: how many different colors the picture has. A blank window has one or two. */
async function countColors(base64) {
  const picture = new Image();
  picture.src = `data:image/png;base64,${base64}`;
  await picture.decode();
  const canvas = new OffscreenCanvas(picture.width, picture.height);
  const context = canvas.getContext('2d');
  context.drawImage(picture, 0, 0);
  return new Set(new Uint32Array(context.getImageData(0, 0, canvas.width, canvas.height).data.buffer)).size;
}

/** Starts the app with the data in [profile], waits until the game has loaded and runs [use] with it. */
async function withApp(profile, use) {
  const args = [`--remote-debugging-port=${PORT}`, `--user-data-dir=${profile}`];
  // Chromium refuses to run as root with its sandbox on; only containers do that.
  if (process.platform === 'linux' && process.getuid() === 0) args.push('--no-sandbox');
  const child = spawn(program, args, { stdio: 'inherit' });
  let exited = null;
  child.on('exit', (code, signal) => { exited = `the app stopped early (${signal || code})`; });
  child.on('error', (error) => { exited = error.message; });
  const alive = () => { if (exited) { console.error(exited); process.exit(1); } };
  try {
    const page = await until('the game window', async () => {
      alive();
      const targets = await (await fetch(`http://127.0.0.1:${PORT}/json`)).json();
      return targets.find((target) => target.type === 'page' && target.url.startsWith(SITE_URL));
    });
    const { send, evaluate } = await connect(page.webSocketDebuggerUrl);
    await until('the game to load', () => {
      alive();
      return evaluate("document.readyState === 'complete' && !document.getElementById('loading')");
    });
    await use({ send, evaluate, alive });
    // Closed as a player does it, so that the app can finish writing what it stores.
    send('Browser.close').catch(() => {});
    await Promise.race([new Promise((resolve) => (exited ? resolve() : child.on('exit', resolve))), wait(10_000)]);
  } finally {
    child.kill();
  }
}

async function main() {
  const profile = fs.mkdtempSync(path.join(os.tmpdir(), 'mcg-smoke-'));
  await withApp(profile, async ({ send, evaluate, alive }) => {
    check(true, 'the game loaded');
    // A canvas can exist and stay blank, so look at what the window really shows.
    const image = await until('the game to draw', async () => {
      alive();
      const { data } = await send('Page.captureScreenshot', { format: 'png' });
      return await evaluate(`(${countColors})("${data}")`) > 100 && data;
    });
    // The page may still load once more to recover its drawing: ask again if that cuts a question off.
    const answer = async (expression) => (await until('an answer', async () => {
      alive();
      return { value: await evaluate(expression) };
    })).value;
    if (screenshot) fs.writeFileSync(screenshot, Buffer.from(image, 'base64'));
    check(true, 'the game is drawing');
    check(await answer('window.isSecureContext && !!crypto.subtle'), 'encryption for remote play is available');
    check(await answer("typeof require === 'undefined' && typeof process === 'undefined'"), 'the page has no access to the computer');
    check(await answer("fetch('licenses/LICENSE.txt').then((r) => r.ok)"), 'license texts are included');
    check(await answer("fetch('https://example.com/', { mode: 'no-cors' }).then(() => fetch('missing.txt')).then((r) => r.status === 404)"), 'other addresses are answered inside the app');
    check(await answer("localStorage.setItem('mcg-smoke', '1'), localStorage.getItem('mcg-smoke') === '1'"), 'settings and saves can be stored');
    check(await answer("Notification.permission === 'granted' && typeof mcgDesktop.comeForward === 'function'"), 'turn alerts can be shown');
    const agent = await answer('navigator.userAgent');
    for (const language of LANGUAGES) {
      // The game starts in the computer's language. Cantonese goes by Hong Kong's Chinese there.
      await send('Emulation.setUserAgentOverride', { userAgent: agent, acceptLanguage: language === 'yue' ? 'zh-HK' : language });
      await send('Page.reload');
      await until(`the game in ${language}`, () => {
        alive();
        return evaluate(`document.documentElement.lang === '${language}' && !document.getElementById('loading')`);
      });
      let before = 0;
      const fonts = await until(`the letters of ${language}`, async () => {
        alive();
        const now = await evaluate(`(${askedFonts})('${FONT_ORIGIN}')`);
        const settled = now.asked > 0 && now.asked === before;
        before = now.asked;
        return settled && now;
      });
      if (fonts.missing.length) throw new Error(`${language} needs fonts that aren't in the app: ${fonts.missing.join(', ')}`);
      if (screenshot) {
        const { data } = await send('Page.captureScreenshot', { format: 'png' });
        fs.writeFileSync(screenshot.replace(/\.png$/, `-${language}.png`), Buffer.from(data, 'base64'));
      }
      check(true, `the letters of ${language} are in the app (${fonts.asked} fonts)`);
    }
    // What the game stores when a player chooses this language (WebPrefs.kt).
    await answer("localStorage.setItem('mcg.language.v1', 'uk')");
  });
  await withApp(profile, async ({ evaluate, alive }) => {
    await until('the game in the language chosen before', () => {
      alive();
      return evaluate("document.documentElement.lang === 'uk' && !document.getElementById('loading')");
    });
    check(true, 'a chosen language is still there after a restart');
  });
}

main().then(() => process.exit(0), (error) => {
  console.error(`FAILED: ${error.message}`);
  process.exit(1);
});
