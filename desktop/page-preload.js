'use strict';

// The two things about its window that the game's page can't do itself, both for turn alerts.
const { contextBridge, ipcRenderer } = require('electron');

contextBridge.exposeInMainWorld('mcgDesktop', {
  /** The alert was pressed. */
  comeForward: () => ipcRenderer.send('come-forward'),
  /** Marks the app in the taskbar or dock until the player looks. */
  wantAttention: (wanted) => ipcRenderer.send('want-attention', wanted === true),
});
