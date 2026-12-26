// The built site on a port of its own, where a test can publish a newer release, damage files or go offline.
const { createHash } = require('node:crypto');
const { readdirSync, readFileSync } = require('node:fs');
const { createServer } = require('node:http');
const path = require('node:path');

const BUILT = path.join(__dirname, '../build/dist/wasmJs/productionExecutable');
const RELEASE = /^const RELEASE = (.*);$/m;
const TYPES = {
  '.html': 'text/html', '.js': 'text/javascript', '.json': 'application/json', '.png': 'image/png',
  '.svg': 'image/svg+xml', '.wasm': 'application/wasm', '.ttf': 'font/ttf', '.txt': 'text/plain',
};

const sha256 = (bytes) => createHash('sha256').update(bytes).digest('hex');

function readSite(folder) {
  const files = new Map();
  for (const entry of readdirSync(folder, { recursive: true, withFileTypes: true })) {
    if (!entry.isFile() || entry.name.endsWith('.map')) continue;
    const file = path.join(entry.parentPath, entry.name);
    files.set(path.relative(folder, file).split(path.sep).join('/'), readFileSync(file));
  }
  return files;
}

async function startSite(folder = BUILT) {
  const files = readSite(folder);
  const damaged = new Set();
  const asked = [];
  let online = true;
  const server = createServer((request, response) => {
    if (!online) { request.socket.destroy(); return; }
    let name = decodeURIComponent(new URL(request.url, 'http://localhost').pathname).slice(1);
    if (name === '' || name.endsWith('/')) name += 'index.html';
    asked.push(name);
    const body = files.get(name);
    if (!body) { response.writeHead(404).end(); return; }
    // The same ten minutes in the browser's cache as on GitHub Pages.
    response.writeHead(200, { 'Content-Type': TYPES[path.extname(name)] || 'application/octet-stream', 'Cache-Control': 'max-age=600', ETag: `"${sha256(body)}"` });
    response.end(damaged.has(name) ? body.subarray(0, body.length >> 1) : body);
  });
  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
  return {
    url: `http://localhost:${server.address().port}/`,
    /** The files the site has been asked for. */
    asked,
    /** Changes files, each with a function from its old text to its new one, and lists them in sw.js as the build does. */
    publish(changes) {
      const script = files.get('sw.js').toString();
      const release = JSON.parse(RELEASE.exec(script)[1]);
      for (const [name, change] of Object.entries(changes)) {
        const body = Buffer.from(change(files.get(name).toString()));
        files.set(name, body);
        release.files[name] = sha256(body);
      }
      release.version = sha256(JSON.stringify(release.files)).slice(0, 16);
      files.set('sw.js', Buffer.from(script.replace(RELEASE, () => `const RELEASE = ${JSON.stringify(release)};`)));
    },
    /** Cuts off a file halfway, as a bad connection might, until [mend]. */
    damage(name) { damaged.add(name); },
    mend() { damaged.clear(); },
    goOffline() { online = false; server.closeAllConnections(); },
    goOnline() { online = true; },
    close: () => new Promise((resolve) => { server.close(resolve); server.closeAllConnections(); }),
  };
}

module.exports = { startSite };
