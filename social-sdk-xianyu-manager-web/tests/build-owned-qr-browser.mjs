// Invoked from the Java test with an empty @TempDir. No .env or app shell.
import { build } from 'vite'
import vue from '@vitejs/plugin-vue'
import { resolve, isAbsolute } from 'node:path'
import { mkdir } from 'node:fs/promises'
const outDir = process.argv[2]
if (!isAbsolute(outDir)) throw new Error('temporary directory required')
await mkdir(outDir)
await build({
  configFile: false, envFile: false, envDir: false, publicDir: false, logLevel: 'error',
  define: { 'import.meta.env.BASE_API_URL': JSON.stringify('/api') },
  plugins: [vue(), {
    name: 'no-live-router',
    resolveId(id) { if (id === 'mock-router') return '\0mock-router' },
    load(id) { if (id === '\0mock-router') return 'export default {push: async()=>{throw new Error("redirect")}}' }
  }],
  resolve: { alias: [
    {find:'@/router',replacement:'mock-router'}, {find:'@', replacement: resolve('src')}
  ]},
  build: {
    outDir, emptyOutDir:false, minify:false, cssCodeSplit:false,
    rollupOptions: {
      input: resolve('tests/owned-qr-browser.mjs'),
      output: {entryFileNames:'test.js',assetFileNames:'test.[ext]',inlineDynamicImports:true}
    }
  }
})
