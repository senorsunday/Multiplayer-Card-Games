'use strict';

// Downloads the fonts for letters that the game's own two fonts lack, such as Japanese, Arabic or ♠, so
// the app can answer for Google Fonts itself (docs/adr/0003):
//   node scripts/fetch-fonts.js [the built site] [where to put them]
// Compose names each of them in its WebAssembly, so an update of Compose brings its own list along.

const fs = require('node:fs/promises');
const path = require('node:path');
const { FONT_ORIGIN, fontFile, fontsNamedIn } = require('../site');

const [site = path.join(__dirname, '../../web/build/dist/wasmJs/productionExecutable'), out = path.join(__dirname, '../fonts')] = process.argv.slice(2);
const AT_ONCE = 16;
const TRIES = 4;

async function download(name) {
  const file = fontFile(out, `${FONT_ORIGIN}/s/${name}`);
  // The version is part of the name, so a font that is already here is the right one.
  if (await fs.stat(file).catch(() => null)) return;
  for (let attempt = 1; ; attempt++) {
    try {
      const response = await fetch(`${FONT_ORIGIN}/s/${name}`, { signal: AbortSignal.timeout(30_000) });
      if (!response.ok) throw new Error(`answer ${response.status}`);
      const bytes = Buffer.from(await response.arrayBuffer());
      if (bytes.toString('latin1', 0, 4) !== 'wOF2') throw new Error('not a font');
      await fs.mkdir(path.dirname(file), { recursive: true });
      // Renamed only once complete, so a stopped run leaves no half font behind.
      await fs.writeFile(`${file}.part`, bytes);
      await fs.rename(`${file}.part`, file);
      return;
    } catch (error) {
      if (attempt === TRIES) throw new Error(`${name}: ${error.message}`);
      await new Promise((resolve) => setTimeout(resolve, attempt * 1000));
    }
  }
}

async function main() {
  const names = new Set();
  for (const file of await fs.readdir(site)) {
    if (file.endsWith('.wasm')) for (const name of fontsNamedIn(await fs.readFile(path.join(site, file)))) names.add(name);
  }
  // Compose lists about a thousand. Far fewer means that it now names them in another way.
  if (names.size < 500) throw new Error(`found only ${names.size} fonts named in ${site}`);
  const waiting = [...names];
  await Promise.all(Array.from({ length: AT_ONCE }, async () => {
    while (waiting.length) await download(waiting.pop());
  }));
  console.log(`${names.size} fonts are in ${out}`);
}

main().catch((error) => {
  console.error(`FAILED: ${error.message}`);
  process.exit(1);
});
