// Assemble the WeChat client from each module's own page sources.
import { cpSync, readFileSync, writeFileSync, readdirSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { resolve } from 'node:path'

const root = fileURLToPath(new URL('../', import.meta.url))
const src = resolve(root,'src')
function copy(from,to) {
  const target=resolve(src,to)
  // Only overwrite these derived paths when source files are assembled.
  cpSync(resolve(root,from),target,{recursive:true,force:true})
}
copy('../mini/src/pages/trade','pages/trade')
copy('../miniapp/src/static','static')
copy('../mini/src/static','static/trade')
copy('../recycle-miniapp/src/pages/recycle','pages/recycle')
copy('../recycle-miniapp/src/static','static/recycle')
for (const entry of ['components','api.ts','records.ts','images.ts','meeting.ts','pages/gift']) {
  copy('../miniapp/src/'+entry,entry==='pages/gift'?entry:'gift/'+entry)
}
// Keep the gift's relative module paths isolated from user-center API helpers.
for (const file of readdirSync(resolve(src,'pages/gift'))) {
  if (!file.endsWith('.vue')) continue
  const path=resolve(src,'pages/gift',file)
  writeFileSync(path,readFileSync(path,'utf8').replaceAll('../../','../../gift/'))
}
const trade=resolve(src,'pages/trade/index.vue')
writeFileSync(trade,readFileSync(trade,'utf8').replaceAll('/static/','/static/trade/'))
const app=readFileSync(resolve(root,'../miniapp/src/App.vue'),'utf8')
writeFileSync(resolve(src,'gift.css'),app.split('<style>')[1].split('</style>')[0])
