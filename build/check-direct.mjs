import {chromium} from 'playwright'
import {once} from 'node:events'
import {spawn,execFileSync} from 'node:child_process'
import {readFileSync} from 'node:fs'
import {createHmac,createCipheriv,randomUUID} from 'node:crypto'
import {request} from 'node:http'
import {setTimeout as delay} from 'node:timers/promises'
import assert from 'node:assert/strict'
const server=spawn(process.execPath,['mac/server.mjs','--test'],{stdio:['ignore','pipe','inherit']})
const host='http://127.0.0.1:18765'
let browser,upload
try{
  await once(server.stdout,'data')
  const status=async()=>await (await fetch(host+'/status')).json()
  const {pin}=await status()
  browser=await chromium.launch()
  const page=await browser.newPage({viewport:{width:1920,height:1080}})
  page.on('pageerror',console.error)
  await page.goto(host+'/camera')
  await page.waitForFunction(()=>message.textContent.includes('Waiting for the Android'))
  const sign=data=>createHmac('sha256',pin).update(data).digest()
  const body=JSON.stringify({id:randomUUID(),nonce:randomUUID(),time:Date.now(),check:true,wantDirect:true})
  const r=await fetch(host+'/phone',{method:'POST',body,headers:{'X-Proof':sign('phone:'+body).toString('hex')}})
  const text=await r.text()
  assert.equal(sign('mac:'+text).toString('hex'),r.headers.get('x-proof'))
  const {ticket}=JSON.parse(text),key=sign('direct:'+ticket)
  const video=process.argv[2]?readFileSync(process.argv[2]):execFileSync('ffmpeg',[
    '-loglevel','error','-f','lavfi','-i','testsrc2=size=1920x1080:rate=30:duration=12',
    '-c:v','libx264','-profile:v','baseline','-preset','ultrafast','-tune','zerolatency',
    '-g','30','-x264-params','aud=1:repeat-headers=1','-b:v','3200k','-f','h264','-'
  ],{maxBuffer:32*1024*1024})
  const offsets=[]
  for(let i=0;(i=video.indexOf(Buffer.from([0,0,0,1,9]),i))!==-1;i+=5)offsets.push(i)
  offsets.push(video.length)
  assert.ok(offsets.length>300)
  upload=request(host+'/uplink',{method:'POST',headers:{'X-Session':ticket}})
  upload.on('error',e=>console.error(e.message))
  const start=performance.now()
  let obs
  for(let n=0;n<offsets.length-1;n++){
    await delay(Math.max(0,start+n*1000/30-performance.now()))
    const data=video.subarray(offsets[n],offsets[n+1])
    const prefix=Buffer.alloc(6)
    prefix[0]=Number(data.indexOf(Buffer.from([0,0,0,1,103]))!==-1)
    prefix.writeUInt32BE(Math.round(performance.now()),2)
    const iv=Buffer.alloc(12);iv.writeUInt32BE(n,8)
    const enc=createCipheriv('aes-256-gcm',key,iv)
    const packet=Buffer.concat([Buffer.alloc(4),enc.update(prefix),enc.update(data),enc.final(),enc.getAuthTag()])
    packet.writeUInt32BE(packet.length-4)
    upload.write(packet)
    if(n%60===59){
      const {wire,stats,frames}=await status()
      console.log(n+1,frames,wire.fps,stats?.fps,stats?.gap,stats?.stalls,stats?.problem)
      if(n>110){assert.equal(frames,'1920 × 1080');assert.equal(stats.stalls,0)}
      obs=stats
    }
  }
  assert.ok(obs.fps>=27)
  assert.equal(await page.locator('canvas').isVisible(),true)
  console.log('Direct video:',obs)
  upload.end()
  const replay=await fetch(host+'/uplink',{method:'POST',headers:{'X-Session':ticket}})
  assert.equal(replay.status,403)
}finally{upload?.destroy();await browser?.close();server.kill()}
