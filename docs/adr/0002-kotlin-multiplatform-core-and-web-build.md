# Kotlin Multiplatform core and a WebAssembly build on GitHub Pages

The browser version should reuse the existing engine instead of reimplementing 300 games. So `:core` became a Kotlin Multiplatform module with JVM and `wasmJs` targets, and a new `:web` module renders it with Compose Multiplatform, served from GitHub Pages. JVM-only APIs in `:core` (`BigInteger`, `SecureRandom`, `MessageDigest`, `Deflater`/`Inflater`, `Normalizer`, `Locale`, resource streams) sit behind `expect`/`actual` declarations. On the JVM they stay as type aliases or thin calls to the same classes, so the move to Multiplatform itself doesn't change Android behaviour or wire formats. (Turn codes changed separately, to MCGT2, before the first release; MCGT1 codes aren't read.) The wasm side uses JS `BigInt`, `crypto.getRandomValues` and pure-Kotlin SHA-2, DEFLATE and CRC-32, which produce output byte-compatible with the JVM codecs.

## Considered Options

- **Hand-written HTML/JS UI calling a wasm core.** This reuses less: the card renderer and table layout would be written twice in two languages.
- **Sharing the Android Compose UI directly.** This is the long-term goal. It is deferred because the Android screens depend on Android resources and platform services, and moving them needs the Android toolchain to verify.

## Consequences

- A browser can't open raw sockets, Nearby, or USB accessory links, or host the Wi-Fi Browser Host. So the web build offers the Local bucket, QR/NFC/audio Same-room methods, and the relay, zero-server WebRTC and turn-code Remote methods.
- The Go relay accepts the GitHub Pages origin, so browser and Android Players can share a table.
