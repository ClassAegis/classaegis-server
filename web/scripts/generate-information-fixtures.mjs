import { mkdir, writeFile } from 'node:fs/promises'
const root = new URL('../public/demo/information/',import.meta.url)
await mkdir(root,{ recursive:true })
for (const [file,title,subtitle,accent] of [
  ['welcome.svg','向光而行，向学而生','CAMPUS LIFE  /  阅读 · 思考 · 成长','#5488ba'],
  ['safety.svg','课间十分钟，安全伴我行','轻声慢步 · 文明休息 · 远离追逐打闹','#4a9c86'],
]) {
  await writeFile(new URL(file,root),`<svg xmlns="http://www.w3.org/2000/svg" width="1600" height="900" viewBox="0 0 1600 900"><rect width="1600" height="900" fill="#f1f5f7"/><path d="M1100 0h500v900h-240z" fill="${accent}" opacity=".1"/><circle cx="1370" cy="260" r="220" fill="${accent}" opacity=".1"/><path d="M1150 610v-180h150v180m-190 0h230m-250 80h290" fill="none" stroke="${accent}" stroke-width="12" opacity=".6"/><rect x="120" y="200" width="50" height="7" fill="${accent}"/><text x="120" y="285" font-family="Microsoft YaHei, sans-serif" font-size="28" fill="${accent}">课佑 · 校园信息</text><text x="120" y="430" font-family="Microsoft YaHei, sans-serif" font-size="60" fill="#34485c">${title}</text><text x="124" y="495" font-family="Microsoft YaHei, sans-serif" font-size="25" fill="#7b8a9a">${subtitle}</text><text x="124" y="760" font-family="Microsoft YaHei, sans-serif" font-size="20" fill="#9ba8b3">前端演示素材 · 本地生成</text></svg>`)
}
const sampleRate=16000, seconds=2, count=sampleRate*seconds, wav=Buffer.alloc(44+count*2)
wav.write('RIFF'); wav.writeUInt32LE(36+count*2,4); wav.write('WAVEfmt ',8); wav.writeUInt32LE(16,16); wav.writeUInt16LE(1,20); wav.writeUInt16LE(1,22); wav.writeUInt32LE(sampleRate,24); wav.writeUInt32LE(sampleRate*2,28); wav.writeUInt16LE(2,32); wav.writeUInt16LE(16,34); wav.write('data',36); wav.writeUInt32LE(count*2,40)
for(let i=0;i<count;i++){ const t=i/sampleRate, envelope=Math.max(0,1-t/seconds)*Math.min(1,t/.04); wav.writeInt16LE(Math.round(Math.sin(2*Math.PI*(t<1?523.25:659.25)*t)*envelope*1800),44+i*2) }
await writeFile(new URL('chime.wav',root),wav)
console.log('已生成 2 张 SVG 和 1 个 2 秒合成 WAV，均为本地演示素材。')
