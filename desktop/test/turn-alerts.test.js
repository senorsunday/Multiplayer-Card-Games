'use strict';

const test = require('node:test');
const assert = require('node:assert');
const fs = require('node:fs');
const path = require('node:path');

const read = (file) => fs.readFileSync(path.join(__dirname, '..', file), 'utf8');

test('Windows knows the app by the name on its Start menu shortcut', () => {
  const [, appId] = read('electron-builder.yml').match(/^appId: (\S+)$/m);
  assert.ok(read('main.js').includes(`app.setAppUserModelId('${appId}')`));
});

test('packages carry every file the app runs from', () => {
  const packaged = read('electron-builder.yml');
  const named = [...read('main.js').matchAll(/'(?:\.\/)?([\w-]+(?:\.js|\.html))'/g)].map(([, file]) => file);
  assert.ok(named.includes('page-preload.js'));
  for (const file of named) assert.match(packaged, new RegExp(`^  - ${file.replace('.', '\\.')}$`, 'm'));
});
