// Multiplayer Card Games: the page's side of the copy kept on the device (sw.js), MIT.
// Only the installed game keeps a copy, so a visit in the browser is always the site as it is now.
(function () {
  const workers = navigator.serviceWorker;
  const isApp = navigator.standalone === true || matchMedia('(display-mode: standalone)').matches;
  // The desktop apps carry the game's files themselves (docs/adr/0003): a second copy would outlive their updates.
  const possible = !!workers && !!window.caches && window.isSecureContext && !/ Electron\//.test(navigator.userAgent);
  const hadCopy = possible && !!workers.controller;
  const HOUR = 3600000;

  let registration = null;
  let copy = hadCopy ? 'ready' : 'none'; // none, saving, ready or failed
  let newer = false;
  let prompt = null;
  let installed = isApp;
  let asked = false; // the player pressed "Update"
  let checkedAt = Date.now();
  let onChange = () => {};
  const changed = () => onChange();
  const isLoading = () => !!document.getElementById('loading');

  function takeOver(worker, evenIfOpen) {
    return new Promise((done) => {
      const channel = new MessageChannel();
      channel.port1.onmessage = (event) => done(event.data === true);
      worker.postMessage({ type: 'take-over', evenIfOpen }, [channel.port2]);
    });
  }

  if (possible) {
    let reloading = false;
    // A newer release took over. A page that is still loading starts again on it; a running game goes on as it is.
    workers.addEventListener('controllerchange', () => {
      if (reloading || !(asked || (hadCopy && isLoading()))) return;
      reloading = true;
      location.reload();
    });
  }

  /** Files this page loaded before there was a copy: asked for again, the copy keeps them. */
  function keepWhatWasLoaded() {
    for (const { name } of performance.getEntriesByType('resource')) {
      if (name.includes('/catalog/i18n/') || name.startsWith('https://fonts.gstatic.com/s/')) fetch(name).catch(() => {});
    }
  }

  function follow(worker) {
    if (!worker) return;
    const look = () => {
      if (worker.state === 'activated') {
        if (copy !== 'ready') { copy = 'ready'; keepWhatWasLoaded(); }
      } else if (worker.state === 'redundant') {
        if (copy === 'saving' && !registration.active) copy = 'failed';
      } else if (copy !== 'ready') {
        copy = 'saving';
      }
      newer = !!(registration.active && registration.waiting);
      changed();
    };
    worker.addEventListener('statechange', look);
    look();
  }

  async function save() {
    if (!possible || copy === 'saving') return;
    if (copy !== 'ready') { copy = 'saving'; changed(); }
    try {
      // Every check asks the site itself for sw.js, past the browser's cache.
      registration = await workers.register('sw.js', { updateViaCache: 'none' });
      registration.addEventListener('updatefound', () => follow(registration.installing));
      [registration.installing, registration.waiting, registration.active].forEach(follow);
      if (registration.active) look();
      // Asks the browser not to clear the game and its saved matches when space runs low.
      if (navigator.storage && navigator.storage.persist) navigator.storage.persist().catch(() => {});
    } catch (error) {
      if (copy !== 'ready') { copy = 'failed'; changed(); }
    }
  }

  /** Looks for a newer release. The browser does so at every start by itself, but an app can stay open for days. */
  function look() {
    checkedAt = Date.now();
    registration.update().catch(() => {});
  }

  function saveWhenIdle() {
    if (!possible || !(installed || hadCopy)) return;
    // The game loads first; its files then come from the browser's cache.
    const since = Date.now();
    const timer = setInterval(() => {
      if (isLoading() && Date.now() - since < 30000) return;
      clearInterval(timer);
      save();
    }, 500);
    const again = () => {
      if (document.visibilityState !== 'visible') return;
      if (copy === 'failed') save();
      else if (registration && registration.active && Date.now() - checkedAt > HOUR) look();
    };
    document.addEventListener('visibilitychange', again);
    window.addEventListener('online', again);
  }

  window.addEventListener('beforeinstallprompt', (event) => {
    event.preventDefault(); // offered in Settings instead of over the game
    prompt = event;
    changed();
  });
  window.addEventListener('appinstalled', () => {
    prompt = null;
    if (!installed) { installed = true; saveWhenIdle(); }
    changed();
  });
  window.addEventListener('online', changed);
  window.addEventListener('offline', changed);

  window.mcgOffline = {
    /** Starts the game with [start], on the newest release that is on this device. */
    async begin(start) {
      let started = false;
      const go = () => { if (!started) { started = true; start(); saveWhenIdle(); } };
      if (!hadCopy) { go(); return; }
      setTimeout(go, 3000); // whatever happens below, the game starts
      try {
        const found = await workers.getRegistration();
        // Taking over reloads this page (see controllerchange).
        if (found && found.waiting && await takeOver(found.waiting, false)) return;
      } catch (error) { /* the old release still plays */ }
      go();
    },
    /** Drops the copy when the site can be reached, so the next load comes from there. */
    async startAfresh() {
      if (!hadCopy) return;
      try {
        const answer = await fetch('offline-manifest.json', { cache: 'no-store' });
        if (!answer.ok) return;
        const found = await workers.getRegistration();
        if (found) await found.unregister();
        for (const name of await caches.keys()) if (name.startsWith('mcg-site-')) await caches.delete(name);
      } catch (error) { /* offline: the copy is all there is */ }
    },
    /** What the screens show, as "place,copy,newer,online": place is none, app, prompt, ios or browser. */
    state() {
      const ios = /iP(hone|ad|od)/.test(navigator.userAgent) || (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1);
      const place = !possible ? 'none' : isApp || copy !== 'none' ? 'app' : prompt ? 'prompt' : ios ? 'ios' : 'browser';
      return [place, copy, newer, navigator.onLine !== false].join();
    },
    /** Addresses of the fonts kept with the copy. */
    async fonts() {
      if (!hadCopy) return [];
      try {
        return (await (await caches.open('mcg-fonts')).keys()).map((request) => request.url);
      } catch (error) { return []; }
    },
    listen(callback) { onChange = callback; },
    retry() { save(); },
    async install() {
      if (!prompt) return;
      const shown = prompt;
      prompt = null;
      try { await shown.prompt(); } catch (error) { /* already shown */ }
      changed();
    },
    /** The player wants the newer release now. The page reloads once it has taken over. */
    update() {
      if (!registration || !registration.waiting) { location.reload(); return; }
      asked = true;
      takeOver(registration.waiting, true);
    },
  };
})();
