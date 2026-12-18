import { build } from 'esbuild';
import { mkdirSync } from 'node:fs';

mkdirSync('dist/api', { recursive: true });
mkdirSync('dist/cleanup', { recursive: true });

const shared = {
  bundle: true,
  platform: 'node',
  target: 'node22',
  format: 'esm',
  sourcemap: true,
  minify: false,
  banner: {
    js: "import { createRequire } from 'module'; const require = createRequire(import.meta.url);"
  }
};

await Promise.all([
  build({
    ...shared,
    entryPoints: ['src/handlers/api.ts'],
    outfile: 'dist/api/index.mjs'
  }),
  build({
    ...shared,
    entryPoints: ['src/handlers/cleanup.ts'],
    outfile: 'dist/cleanup/index.mjs'
  })
]);

console.log('Built dist/api/index.mjs and dist/cleanup/index.mjs');
