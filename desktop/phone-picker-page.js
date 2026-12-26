'use strict';

const at = (id) => document.getElementById(id);

window.phoneList.onShow((texts, phones) => {
  document.documentElement.lang = texts.lang;
  document.documentElement.dir = texts.lang === 'ar' ? 'rtl' : 'ltr';
  document.title = texts.title;
  at('title').textContent = texts.title;
  at('empty').textContent = phones.length ? '' : texts.empty;
  at('cancel').textContent = texts.cancel;
  // Changed in place, so a phone that turns up doesn't move the keyboard focus.
  const rows = new Map([...at('phones').children].map((row) => [row.dataset.id, row]));
  for (const phone of phones) {
    let row = rows.get(phone.id);
    if (!row) {
      row = document.createElement('li');
      row.dataset.id = phone.id;
      const button = document.createElement('button');
      button.type = 'button';
      button.addEventListener('click', () => window.phoneList.pick(phone.id));
      row.append(button);
      at('phones').append(row);
    }
    rows.delete(phone.id);
    row.firstChild.textContent = phone.name || texts.unnamed;
  }
  for (const row of rows.values()) row.remove();
});

at('cancel').addEventListener('click', () => window.phoneList.pick(''));
document.addEventListener('keydown', (event) => { if (event.key === 'Escape') window.phoneList.pick(''); });
