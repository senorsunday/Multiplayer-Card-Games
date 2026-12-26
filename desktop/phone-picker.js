'use strict';

// The list of nearby phones that host a Bluetooth table. Browsers bring their own; Electron leaves it
// to the app. Kept free of Electron so `npm test` can check it with plain Node.js.

// Chromium stops looking after a minute and doesn't say so.
const SEARCH_MS = 60_000;

/**
 * Returns the handler for a page's `select-bluetooth-device` event. Electron repeats the event, with a new
 * callback, for every phone it finds, until one of the callbacks gets a phone's id or '' for none.
 *
 * [openWindow] shows an empty list and returns { show(phones), close() }. It reports the phone picked, or
 * '' when the window is closed, to the function it is given.
 */
function phonePicker(openWindow, searchMs = SEARCH_MS) {
  let open = null;

  function finish(picker, id) {
    if (open !== picker) return;
    open = null;
    clearTimeout(picker.timer);
    picker.window.close();
    picker.answer(id);
  }

  return (event, devices, callback) => {
    event.preventDefault();
    if (!open) {
      const picker = { answer: callback, phones: [] };
      open = picker;
      picker.window = openWindow((id) => finish(picker, picker.phones.some((phone) => phone.id === id) ? id : ''));
      picker.timer = setTimeout(() => { if (picker.phones.length === 0) finish(picker, ''); }, searchMs);
    }
    open.answer = callback;
    open.phones = devices.map(({ deviceId, deviceName }) => ({ id: deviceId, name: deviceName || '' }));
    open.window.show(open.phones);
  };
}

module.exports = { phonePicker };
