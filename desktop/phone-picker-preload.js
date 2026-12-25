'use strict';

const { contextBridge, ipcRenderer } = require('electron');

contextBridge.exposeInMainWorld('phoneList', {
  onShow: (show) => ipcRenderer.on('phones', (_event, texts, phones) => show(texts, phones)),
  pick: (id) => ipcRenderer.send('pick', id),
});
