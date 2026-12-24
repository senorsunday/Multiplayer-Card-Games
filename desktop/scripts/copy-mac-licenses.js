'use strict';

// Windows and Linux builds keep Electron's and Chromium's license files beside the program. On a Mac
// they land outside the .app and would be left out of the .dmg, so copy them inside it.

const fs = require('node:fs/promises');
const path = require('node:path');

exports.default = async ({ electronPlatformName, appOutDir, packager }) => {
  if (electronPlatformName !== 'darwin') return;
  const target = path.join(appOutDir, `${packager.appInfo.productFilename}.app`, 'Contents', 'Resources', 'licenses');
  await fs.mkdir(target, { recursive: true });
  for (const name of ['LICENSE.electron.txt', 'LICENSES.chromium.html']) {
    await fs.copyFile(path.join(appOutDir, name), path.join(target, name));
  }
};
