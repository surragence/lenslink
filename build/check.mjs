import {chromium} from 'playwright'
import {createHmac,randomUUID} from 'node:crypto'
import assert from 'node:assert/strict'
import {spawn} from 'node:child_process'
import {once} from 'node:events'
const live=process.argv.includes('--obs')
const app=live?null:spawn(process.execPath,['mac/server.mjs','--test'],{stdio:['ignore','pipe','inherit']})
const url=live?'http://127.0.0.1:8765':'http://127.0.0.1:18765'
let browser
try{
 if(app)await once(app.stdout,'data')
 browser=await chromium.launch()
 const sender=await browser.newPage({viewport:{width:1050,height:770}})
 const receiver=await browser.newPage()
 for(const p of [sender,receiver])p.on('pageerror',console.error)
 await sender.goto(url)
 await sender.waitForSelector('#qr svg')
 await sender.screenshot({path:'build/mac.png'})
 if(!live)await receiver.goto(url+'/camera')
 const {pin,phone,obs}=await (await fetch(url+'/status')).json()
 if(live)assert.ok(obs&&!phone,'Needs an idle OBS receiver')
 const sign=s=>createHmac('sha256',pin).update(s).digest('hex')
 if(!live){
   await receiver.getByText(/Waiting for the Android camera/).waitFor({timeout:3000})
   const {time}=await (await fetch(url+'/clock')).json()
   const nonce=randomUUID(),body=JSON.stringify({id:randomUUID(),nonce,time,check:true})
   const response=await fetch(url+'/phone',{method:'POST',body,headers:{'X-Proof':sign('phone:'+body)}})
   const text=await response.text()
   assert.equal(response.headers.get('x-proof'),sign('mac:'+text))
   assert.equal(JSON.parse(text).nonce,nonce)
   console.log('Waiting screen and pairing preflight passed')
 }
 assert.equal((await fetch(url+'/phone',{method:'POST',body:'{}'})).status,403)
 let id
 async function request(offer){
   const nonce=randomUUID()
   const body=JSON.stringify({id,nonce,time:Date.now(),offer})
   const r=await fetch(url+'/phone',{method:'POST',body,headers:{'X-Proof':sign('phone:'+body)}})
   const text=await r.text()
   assert.equal(sign('mac:'+text),r.headers.get('x-proof'))
   assert.equal(JSON.parse(text).nonce,nonce)
   return JSON.parse(text)
 }
 async function stream(){
   id=randomUUID()
   const offer=await sender.evaluate(async()=>{
     window.pc?.close()
     const pc=window.pc=new RTCPeerConnection({iceServers:[]})
     const canvas=document.createElement('canvas')
     canvas.width=1920;canvas.height=1080
     const ctx=canvas.getContext('2d')
     clearInterval(window.paint)
     window.paint=setInterval(()=>{ctx.fillStyle='#2153d9';ctx.fillRect(0,0,1920,1080);ctx.fillStyle='white';ctx.font='64px sans-serif';ctx.fillText('LensLink   /   1080p test',620,530);ctx.fillRect(620,590,Date.now()%2000/3,8)},33)
     const video=canvas.captureStream(30)
     const track=video.getVideoTracks()[0]
     track.contentHint='detail'
     const sender=pc.addTrack(track,video)
     const p=sender.getParameters()
     p.degradationPreference='maintain-resolution'
     p.encodings[0].maxBitrate=5500000
     p.encodings[0].scaleResolutionDownBy=1
     await sender.setParameters(p)
     await pc.setLocalDescription()
     if(pc.iceGatheringState!=='complete')await new Promise(resolve=>pc.onicegatheringstatechange=()=>{if(pc.iceGatheringState==='complete')resolve()})
     return pc.localDescription.sdp
   })
   let data=await request(offer)
   for(let i=0;i<40&&!data.answer;i++){await sender.waitForTimeout(150);data=await request()}
   assert.ok(data.answer)
   await sender.evaluate(sdp=>pc.setRemoteDescription({type:'answer',sdp}),data.answer)
   if(!live)await receiver.waitForFunction(()=>document.querySelector('video').getVideoPlaybackQuality().totalVideoFrames>8&&document.querySelector('video').videoWidth===1920&&getComputedStyle(document.querySelector('video')).visibility==='visible',null,{timeout:3700}).catch(async e=>{
     console.log(offer.match(/a=candidate:.*/g),data.answer.match(/a=candidate:.*/g))
     for(const p of [sender,receiver])console.log(await p.evaluate(async()=>[pc?.connectionState,document.querySelector('video')?.videoWidth,pc&&[...(await pc.getStats()).values()].filter(s=>s.type==='candidate-pair'||s.type==='outbound-rtp').map(s=>[s.state,s.framesEncoded])]))
     throw e
   })
   await sender.waitForFunction(()=>document.querySelector('#state').textContent.includes('1920 × 1080'),null,{timeout:4000})
   console.log('1920x1080 stream received, status live')
 }
 await stream()
 if(!live){
 await sender.waitForFunction(()=>document.querySelector('#diagnostic').textContent.includes('Mbps'),null,{timeout:5000})
 console.log(await sender.locator('#diagnostic').innerText())
 await receiver.reload()
 let restart=false
 for(let i=0;i<14&&!restart;i++){await sender.waitForTimeout(450);restart=(await request()).restart}
 assert.ok(restart)
 await stream()
 console.log('Reconnect passed')
 await sender.evaluate(async()=>{
   const sender=pc.getSenders()[0],p=sender.getParameters()
   p.encodings[0].scaleResolutionDownBy=2
   await sender.setParameters(p)
 })
 await receiver.waitForFunction(()=>video.videoWidth===960&&getComputedStyle(video).visibility==='hidden',null,{timeout:4000})
 console.log('Sub-1080p frames blocked')
 }
}finally{await browser?.close();app?.kill()}
