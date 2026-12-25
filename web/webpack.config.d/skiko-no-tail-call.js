// Safari 27.2 and every iOS 27.2 browser show a blank page after the loading screen, because of a
// WebKit bug in tail calls into WebAssembly. web/webpack/skiko-no-tail-call.cjs explains it and
// rewrites Skiko's wrappers; this registers it and checks that the published bundle has no
// wrapper left that makes a tail call.
;(function () {
  const fs = require('fs');
  const path = require('path');

  // Gradle copies this file into a webpack config under the build directory, so find the loader
  // from the project root instead of from here.
  let root = __dirname;
  while (!fs.existsSync(path.join(root, 'settings.gradle.kts'))) {
    const parent = path.dirname(root);
    if (parent === root) throw new Error('skiko-no-tail-call: could not find the project root from ' + __dirname);
    root = parent;
  }
  const loader = path.join(root, 'web', 'webpack', 'skiko-no-tail-call.cjs');

  config.module = config.module || {};
  config.module.rules = config.module.rules || [];
  config.module.rules.push({
    test: /[\\/]skiko\.m?js$/,
    enforce: 'pre',
    use: [{ loader }],
  });

  // A wrapper left as `(...a) => (X = target)(...a)` is still a tail call; a rewritten one is
  // `(...a) => { try { return target(...a) } catch ... }`, minified or not.
  const TAIL_CALL = /=>\s*\(\s*[\w$]+\s*=\s*[^(){};]+\)\s*\(\s*\.\.\.\s*[\w$]+\s*\)/g;
  const REWRITTEN = /try\s*\{\s*return\s+[^(){};]+\(\s*\.\.\.\s*[\w$]+\s*\)\s*;?\s*\}\s*catch/g;

  config.plugins = config.plugins || [];
  config.plugins.push({
    apply(compiler) {
      const { Compilation, WebpackError } = compiler.webpack;
      compiler.hooks.thisCompilation.tap('SkikoNoTailCallCheck', (compilation) => {
        compilation.hooks.processAssets.tap(
          // After minification, so this checks what is published.
          { name: 'SkikoNoTailCallCheck', stage: Compilation.PROCESS_ASSETS_STAGE_REPORT },
          (assets) => {
            let left = 0;
            let rewritten = 0;
            for (const name of Object.keys(assets)) {
              if (!/\.m?js$/.test(name)) continue;
              const text = assets[name].source().toString();
              left += (text.match(TAIL_CALL) || []).length;
              rewritten += (text.match(REWRITTEN) || []).length;
            }
            if (left > 0) {
              compilation.errors.push(new WebpackError(
                `skiko-no-tail-call: ${left} Skiko wrapper(s) in the bundle still make a tail call, which leaves the page blank in Safari 27.2.`
              ));
            }
            if (rewritten === 0) {
              compilation.errors.push(new WebpackError(
                'skiko-no-tail-call: the bundle has no rewritten Skiko wrappers, so the loader did not run on Skiko. Check its file name in web/webpack.config.d/skiko-no-tail-call.js.'
              ));
            }
          }
        );
      });
    },
  });
})();
