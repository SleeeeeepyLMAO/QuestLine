// Communities, channels, voice and Plus. Run alone: node test3.mjs
import fs from 'fs'
const head=fs.readFileSync('test2.mjs','utf8').split('\n').slice(1,18).filter(l=>!l.startsWith('const a=await')).join('\n')
fs.writeFileSync('.t3.mjs',head+'\n'+fs.readFileSync('test3.body.mjs','utf8')); const {spawnSync}=await import('child_process'); process.exit(spawnSync('node',['.t3.mjs'],{stdio:'inherit'}).status)
