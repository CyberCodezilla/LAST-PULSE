import { defineConfig } from 'astro/config';

export default defineConfig({
  output: 'static',
  site: 'https://lastpulse-frostrelay.vercel.app',
  build: {
    assets: '_astro',
    inlineStylesheets: 'auto',
  },
  compressHTML: true,
});
