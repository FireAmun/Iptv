# Amar Iptv for LG TVs (test app)

This folder holds the first LG webOS app: a small test app, not the finished TV screens. It answers the questions in the [platforms and stores plan](../docs/development/platforms-and-stores.md) on a real LG TV before the screens are built:

- Does the TV play HLS over https and plain `http://`, a live HLS stream and a raw MPEG-TS (`.ts`) stream?
- Can the app read a playlist from a server that sends no CORS headers?
- Do the arrows, OK and Back keys on the LG remote work as expected?

Each test shows its result in the log panel on the right, so a screenshot from a remote test session records it.

## Build

Needs Node.js 24.

```powershell
cd tv-web
npm ci --ignore-scripts
npm run check
npm run package
```

`npm run check` type-checks, runs the unit tests and builds `dist/`. `npm run package` also makes `out/com.fireamun.amariptv_<version>_all.ipk` with LG's `ares-package` tool. CI runs the same steps and keeps the package as the `amar-iptv-lg-test` artifact.

The script is built for Chromium 53, the engine of 2018 LG TVs (webOS 4), so it runs on webOS 4 to webOS 26.

`npm audit` reports issues in the dependencies of LG's `@webos-tools/cli`. That tool only packs the app on the build machine and is not part of the package that goes to the TV.

## Try it

- **In a desktop browser:** serve `dist/` (the `tv-web-preview` entry in `.claude/launch.json` uses port 8766) and use the arrow keys, Enter and Escape for Back. A desktop browser cannot play the raw `.ts` file or read the no-CORS playlist; only the TV can answer those.
- **On LG TVs:** upload the `.ipk` in the LG Seller Lounge (Applications > File Upload), then book a TV in the **webOS Cloud Test Lab**. The lab runs real LG TVs in Korea with the shipping software, for up to three hours a booking.

The LG TV emulator needs VirtualBox, and the virtualization driver limits on the development laptop rule that out. Use the Cloud Test Lab or a real TV instead.

## Test streams

The streams are public test streams that need no login (see `src/streams.ts`). Big Buck Bunny is (c) Blender Foundation, CC BY 3.0. Mux, Unified Streaming and Apple host the streams and may change or stop them.
