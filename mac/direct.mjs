import {randomBytes,createDecipheriv,createHmac} from 'node:crypto'

// One authenticated login grants a single streaming connection. The session
// key never goes on the wire. Every frame has an implicit increasing GCM IV.
export function directVideo(pin){
  let token,expires,active,latest=0,previous=0,previousCapture=0
  let metrics={},bytes=0,frames=0,sample=0
  const outputs=new Set()
  function grant(){
    token=randomBytes(24).toString('hex')
    expires=Date.now()+60000
    return token
  }
  function subscribe(res){
    res.setHeader('Content-Type','application/octet-stream')
    res.setHeader('Cross-Origin-Resource-Policy','same-origin')
    res.socket.setNoDelay(true)
    res.flushHeaders()
    res.needsKey=true
    outputs.add(res)
    res.on('close',()=>outputs.delete(res))
  }
  function frame(data){
    const now=Date.now(),capture=data.readUInt32BE(2)
    if(!frames&&!sample)sample=now
    if(previous){
      const delta=(capture-previousCapture)>>>0
      metrics.captureGap=Math.max(metrics.captureGap,delta)
      metrics.arrivalGap=Math.max(metrics.arrivalGap,now-previous)
      if(delta>160)metrics.captureStalls++
      if(now-previous>160)metrics.networkStalls++
    }
    previousCapture=capture
    latest=previous=now
    bytes+=data.length;frames++
    if(now-sample>=1000){
      metrics.fps=Math.round(frames*1000/(now-sample))
      metrics.mbps=(bytes*0.008/(now-sample)).toFixed(1)
      bytes=frames=0;sample=now
    }
    const packet=Buffer.allocUnsafe(data.length+4)
    packet.writeUInt32BE(data.length);data.copy(packet,4)
    for(const client of outputs){
      if(client.writableLength>256*1024){client.needsKey=true;continue}
      if(client.needsKey&&!data[0])continue
      client.needsKey=false
      client.write(packet)
    }
  }
  async function ingest(req,res){
    const ticket=req.headers['x-session']
    if(!ticket||ticket!==token||Date.now()>expires){res.writeHead(403);res.end();return}
    token=null
    const key=createHmac('sha256',pin).update('direct:'+ticket).digest()
    let pending=Buffer.alloc(0),sequence=0
    req.socket.setTimeout(8000,()=>req.destroy())
    try{
      for await(const chunk of req){
        pending=pending.length?Buffer.concat([pending,chunk]):chunk
        while(pending.length>=4){
          const size=pending.readUInt32BE()
          if(size<23||size>2097152)throw Error('Invalid frame')
          if(pending.length<4+size)break
          const iv=Buffer.alloc(12);iv.writeUInt32BE(sequence++,8)
          const decipher=createDecipheriv('aes-256-gcm',key,iv)
          decipher.setAuthTag(pending.subarray(4+size-16,4+size))
          const data=decipher.update(pending.subarray(4,4+size-16))
          decipher.final()
          pending=pending.subarray(4+size)
          if(sequence===1){
            active?.destroy();active=req
            previous=previousCapture=bytes=frames=sample=0
            metrics={captureGap:0,arrivalGap:0,captureStalls:0,networkStalls:0}
            for(const client of outputs)client.needsKey=true
          }
          if(active!==req)return
          frame(data)
        }
      }
      res.end()
    }catch{req.destroy()}
    finally{if(active===req){active=null;latest=0}}
  }
  return {ingest,grant,subscribe,get live(){return Date.now()-latest<4000},get stats(){return metrics}}
}
