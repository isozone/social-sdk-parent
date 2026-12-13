// Separate entry using production main.js, router and layout; no external configuration.
import {build} from 'vite'
import {resolve,isAbsolute} from 'node:path'
import {mkdir} from 'node:fs/promises'
const outDir=process.argv[2]
if(!isAbsolute(outDir)) throw new Error('temporary output required')
await mkdir(outDir)
await build({
  envFile:false,envDir:false,publicDir:false,mode:'production',logLevel:'error',
  define:{'import.meta.env.BASE_API_URL':JSON.stringify('/api')},
  build:{
    outDir,emptyOutDir:false,minify:false,
    rollupOptions:{
      input:resolve('tests/server-recovery-browser.mjs'),
      output:{entryFileNames:'assets/test.js'}
    }
  }
})
