// Bundles the TypeScript into one script that runs on webOS 4 (Chromium 53, 2018 TVs) and newer,
// then copies the page, styles, icons and appinfo.json next to it in dist/.
import { build } from 'esbuild';
import { cpSync, mkdirSync, rmSync } from 'node:fs';

rmSync('dist', { recursive: true, force: true });
mkdirSync('dist');
await build({
  entryPoints: ['src/main.ts'],
  bundle: true,
  format: 'iife',
  target: 'chrome53',
  outfile: 'dist/main.js',
  logLevel: 'warning',
});
cpSync('static', 'dist', { recursive: true });
