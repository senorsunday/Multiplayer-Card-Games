'use strict';

const test = require('node:test');
const assert = require('node:assert');
const fs = require('node:fs');
const path = require('node:path');
const { SITE_URL, FONT_ORIGIN, isSiteUrl, siteFile, fontFile, fontsNamedIn, isGamePage, withDrawingRecovery, mimeType, leaveQuestion, phoneListTexts, menuTemplate, DOWNLOAD_URL, SOURCE_URL, isExternalUrl } = require('../site');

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
    `${SITE_URL}sw.js`, // the home-screen copy, which would outlive the app's updates
    'not a url',
  ]) {
    assert.strictEqual(siteFile(root, address), null, address);
  }
});

test("the app answers for Google's fonts, and for nothing else there", () => {
  const name = 'notosansjp/v56/-F6j_z-1.0.woff2';
  assert.strictEqual(fontFile(root, `${FONT_ORIGIN}/s/${name}`), path.join(root, 'notosansjp', 'v56', '-F6j_z-1.0.woff2'));
  for (const address of [
    `https://example.com/s/${name}`,
    `${SITE_URL}s/${name}`,
    `${FONT_ORIGIN}/${name}`,
    `${FONT_ORIGIN}/s/notosansjp/v56/`,
    `${FONT_ORIGIN}/s/../../secret.woff2`,
    `${FONT_ORIGIN}/s/%2e%2e/v1/secret.woff2`,
    `${FONT_ORIGIN}/s/a/v1/..%5csecret.woff2`,
    'not a url',
  ]) {
    assert.strictEqual(fontFile(root, address), null, address);
  }
});

test('fonts are found in WebAssembly however it keeps its texts', () => {
  const names = ['notocoloremoji/v39/Yq6P-Kq_x.0.woff2', 'notosans/v42/o-0mIp.woff2'];
  const text = `Noto Color Emoji 0${names[0]}Noto Sans 0${names[1]}fraunces`;
  for (const bytes of [
    Buffer.from(text, 'latin1'),
    Buffer.from(text, 'utf16le'),
    Buffer.concat([Buffer.from([7]), Buffer.from(text, 'utf16le')]),
  ]) {
    assert.deepStrictEqual([...fontsNamedIn(bytes)], names);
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

test('the menus are in the language of the game', () => {
  const resources = path.join(__dirname, '../../core/src/commonMain/resources');
  const read = (file) => fs.readFileSync(path.join(resources, file), 'utf8');
  const missing = () => { throw new Error('missing'); };
  const opened = [];
  const labels = (items) => items.flatMap((item) => [item.label, ...labels(item.submenu || [])]).filter(Boolean);
  for (const mac of [true, false]) {
    const menu = (lang, from = read) => menuTemplate(lang, from, { mac, appName: 'Cards', open: (address) => opened.push(address) });
    assert.deepStrictEqual(labels(menu('en')), labels(menu('en', missing)));
    const count = labels(menu('en')).length;
    for (const lang of ['de', 'ar', 'ja', 'yue']) {
      assert.strictEqual(labels(menu(lang)).length, count);
      assert.ok(!labels(menu(lang)).some((label) => label.includes('%s')));
    }
    assert.strictEqual(menu('de').find((item) => item.role === 'editMenu').submenu[0].label, 'Rückgängig');
    menu('de').at(-1).submenu.forEach((item) => item.click());
  }
  assert.deepStrictEqual(opened, [DOWNLOAD_URL, SITE_URL, SOURCE_URL, DOWNLOAD_URL, SITE_URL, SOURCE_URL]);
});

test('every version links to the same source code', () => {
  const read = (file) => fs.readFileSync(path.join(__dirname, '../..', file), 'utf8');
  assert.ok(read('core/src/commonMain/kotlin/com/cardgames/core/catalog/ProjectLinks.kt').includes(`REPOSITORY = "${SOURCE_URL}"`));
  assert.strictEqual(require('../package.json').repository.url, `git+${SOURCE_URL}.git`);
  for (const page of ['web/src/wasmJsMain/resources/download/index.html', 'app/src/main/assets/web/index.html']) {
    assert.ok(read(page).includes(`href="${SOURCE_URL}"`), page);
  }
});

test('the download page has every text in every language', () => {
  const folder = path.join(__dirname, '../../web/src/wasmJsMain/resources/download');
  const page = fs.readFileSync(path.join(folder, 'index.html'), 'utf8');
  const used = [...page.matchAll(/data-t="(\w+)">/g), ...page.matchAll(/texts\.(\w+)/g)].map((match) => match[1]);
  const markup = (text) => (text.match(/<[^>]+>|\{\w+\}/g) || []).sort();
  const listed = JSON.parse(page.match(/\['ar'[^\]]*\]/)[0].replace(/'/g, '"'));
  const files = fs.readdirSync(folder).filter((file) => file.endsWith('.json')).map((file) => file.replace('.json', ''));
  const languages = fs.readdirSync(path.join(__dirname, '../../core/src/commonMain/resources/catalog/i18n/gameplay'))
    .map((file) => file.replace('.json', '')).filter((lang) => lang !== 'en');
  assert.deepStrictEqual(listed, languages.sort());
  assert.deepStrictEqual(files.sort(), languages);
  const first = JSON.parse(fs.readFileSync(path.join(folder, 'de.json'), 'utf8'));
  for (const lang of languages) {
    const texts = JSON.parse(fs.readFileSync(path.join(folder, `${lang}.json`), 'utf8'));
    assert.deepStrictEqual(Object.keys(texts).sort(), [...new Set(used)].sort(), lang);
    for (const key of Object.keys(texts)) assert.deepStrictEqual(markup(texts[key]), markup(first[key]), `${lang} ${key}`);
  }
});
