'use strict';

const test = require('node:test');
const assert = require('node:assert');
const { phonePicker } = require('../phone-picker');

function setUp(searchMs) {
  const windows = [];
  const answers = [];
  const handler = phonePicker((onPick) => {
    const window = { onPick, shown: [], closed: false, show(phones) { this.shown = phones; }, close() { this.closed = true; onPick(''); } };
    windows.push(window);
    return window;
  }, searchMs);
  let prevented = 0;
  const find = (...names) => handler(
    { preventDefault() { prevented++; } },
    names.map((name) => ({ deviceId: `id-${name}`, deviceName: name })),
    (id) => answers.push([names.length, id]),
  );
  return { windows, answers, find, prevented: () => prevented };
}

test('one list grows as phones turn up, and the latest request gets the choice', () => {
  const { windows, answers, find, prevented } = setUp();
  find();
  find('Ann');
  find('Ann', 'Bo');
  assert.strictEqual(windows.length, 1);
  assert.strictEqual(prevented(), 3);
  assert.deepStrictEqual(windows[0].shown, [{ id: 'id-Ann', name: 'Ann' }, { id: 'id-Bo', name: 'Bo' }]);
  windows[0].onPick('id-Bo');
  assert.deepStrictEqual(answers, [[2, 'id-Bo']]);
  assert.ok(windows[0].closed);
});

test('closing the list picks nothing, and the next search opens a new one', () => {
  const { windows, answers, find } = setUp();
  find('Ann');
  windows[0].onPick('');
  find('Ann');
  assert.strictEqual(windows.length, 2);
  windows[0].onPick('id-Ann'); // Too late.
  windows[1].onPick('id-stranger');
  assert.deepStrictEqual(answers, [[1, ''], [1, '']]);
});

test('a search that finds nobody ends', async () => {
  const { windows, answers, find } = setUp(10);
  find();
  await new Promise((resolve) => setTimeout(resolve, 50));
  assert.deepStrictEqual(answers, [[0, '']]);
  assert.ok(windows[0].closed);
});
