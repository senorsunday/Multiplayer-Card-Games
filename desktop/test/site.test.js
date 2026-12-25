'use strict';

const test = require('node:test');
const assert = require('node:assert');
const fs = require('node:fs');
const path = require('node:path');
const { SITE_URL, isSiteUrl, siteFile, isGamePage, withDrawingRecovery, mimeType, leaveQuestion, phoneListTexts, isExternalUrl } = require('../site');

const root = path.resolve('packaged-site');

test('site addresses map to packaged files', () => {
  assert.strictEqual(siteFile(root, SITE_URL), path.join(root, 'index.html'));
  assert.strictEqual(siteFile(root, `${SITE_URL}?x=1#join=ABC234`), path.join(root, 'index.html'));
  assert.strictEqual(siteFile(root, `${SITE_URL}join/`), path.join(root, 'join', 'index.html'));
  assert.strictEqual(siteFile(root, `${SITE_URL}catalog/i18n/en.json`), path.join(root, 'catalog', 'i18n', 'en.json'));
});

test('nothing outside the packaged site is served', () => {
  for (const address of [
    'https://example.com/Multiplayer-Card-Games/index.html',
    'https://senorsunday.github.io/another-project/',
    'http://senorsunday.github.io/Multiplayer-Card-Games/',
    `${SITE_URL}../secret.txt`,
    `${SITE_URL}%2e%2e/secret.txt`,
    `${SITE_URL}..%2fsecret.txt`,
    `${SITE_URL}..%5csecret.txt`,
    `${SITE_URL}%2fetc/passwd`,
    `${SITE_URL}%00`,
    `${SITE_URL}%zz`,
    'not a url',
  ]) {
    assert.strictEqual(siteFile(root, address), null, address);
  }
});

test('only the game counts as the site', () => {
  assert.strictEqual(SITE_URL, 'https://senorsunday.github.io/Multiplayer-Card-Games/');
  assert.ok(isSiteUrl(`${SITE_URL}#turn=x`));
  assert.ok(!isSiteUrl('https://senorsunday.github.io.example.com/Multiplayer-Card-Games/'));
  assert.ok(!isSiteUrl('https://senorsunday.github.io/'));
});

test('the game page, and nothing else, gets the drawing recovery', () => {
  assert.ok(isGamePage(`${SITE_URL}?x=1#join=ABC234`));
  assert.ok(isGamePage(`${SITE_URL}index.html`));
  assert.ok(!isGamePage(`${SITE_URL}join/`));
  assert.ok(!isGamePage(`${SITE_URL}cardgames.js`));
  const page = fs.readFileSync(path.join(__dirname, '../../web/src/wasmJsMain/resources/index.html'), 'utf8');
  const recovery = withDrawingRecovery(page).indexOf('webglcontextlost');
  assert.ok(recovery > 0 && recovery < withDrawingRecovery(page).indexOf('cardgames.js'));
});

test('only web links leave the app', () => {
  assert.ok(isExternalUrl('https://www.pagat.com/'));
  for (const address of ['file:///etc/passwd', 'javascript:alert(1)', 'smb://host/share', 'nonsense']) {
    assert.ok(!isExternalUrl(address), address);
  }
});

test('WebAssembly gets the type that lets it compile while loading', () => {
  assert.strictEqual(mimeType('skiko.wasm'), 'application/wasm');
  assert.strictEqual(mimeType('file.unknown'), 'application/octet-stream');
});

test('the question before leaving a table and the list of phones are in the language of the game', () => {
  const resources = path.join(__dirname, '../../core/src/commonMain/resources');
  const read = (file) => fs.readFileSync(path.join(resources, file), 'utf8');
  for (const words of [leaveQuestion, phoneListTexts]) {
    const english = words('en', read);
    assert.deepStrictEqual(english, words('en', () => { throw new Error('missing'); }));
    for (const lang of fs.readdirSync(path.join(resources, 'catalog/i18n/gameplay')).map((file) => file.replace('.json', ''))) {
      if (lang === 'en') continue;
      const question = words(lang, read);
      for (const part of Object.keys(english)) assert.notStrictEqual(question[part], english[part], `${lang} ${part}`);
    }
    assert.deepStrictEqual(words('../secret', read), english);
  }
});
