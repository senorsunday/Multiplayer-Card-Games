'use strict';

/**
 * Works around a WebKit bug in Safari 27.2 and every iOS 27.2 browser (WebKit bug 329421, Compose
 * Multiplatform CMP-10986): when JavaScript that WebAssembly called passes 0 or 1 on to a
 * WebAssembly function's float parameter in a tail call, the function receives NaN instead. Every
 * Skiko export wrapper is such a call, so drawing sizes and colours turn into NaN and the page stays
 * blank after the loading screen, with no error.
 *
 * This loader rewrites Skiko's wrappers, which look like
 *
 *     export let X = (...a) => (X = loadedWasm._["X"])(...a)
 *
 * into a call inside `try`, which is never a tail call:
 *
 *     export let X = (...a) => { try { return loadedWasm._["X"](...a); } catch (e) { throw e; } };
 *
 * A wrapper no longer replaces itself with the bare export on its first call, so JavaScript that
 * calls the export later also goes through `try`.
 *
 * Remove this loader and webpack.config.d/skiko-no-tail-call.js once the Safari versions we support
 * have the WebKit fix.
 */
const WRAPPER =
  /export\s+let\s+([A-Za-z_$][\w$]*)\s*=\s*\(\s*\.\.\.\s*([A-Za-z_$][\w$]*)\s*\)\s*=>\s*\(\s*\1\s*=\s*([^()]+?)\s*\)\s*\(\s*\.\.\.\s*\2\s*\)\s*;?/g;

function rewrite(source) {
  let count = 0;
  const code = source.replace(WRAPPER, (_, name, args, target) => {
    count++;
    return `export let ${name} = (...${args}) => { try { return ${target}(...${args}); } catch (e) { throw e; } };`;
  });
  return { code, count };
}

module.exports = function skikoNoTailCall(source) {
  const { code, count } = rewrite(source);
  if (count === 0) {
    // Skiko changed how it writes its wrappers, so the workaround no longer applies. Fail the
    // build rather than ship a page that is blank on iPhones.
    this.emitError(new Error(
      `skiko-no-tail-call: found no Skiko export wrappers to rewrite in ${this.resourcePath}. ` +
      'Check how this Skiko version writes them and update web/webpack/skiko-no-tail-call.cjs.'
    ));
  }
  return code;
};

module.exports.rewrite = rewrite;
