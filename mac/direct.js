// Draw decoded frames on arrival. No media clock, HLS segments or playout queue.
function directPlayer(canvas,setup,message){
  const ctx=canvas.getContext('2d',{alpha:false,desynchronized:true})
  let decoder,reader,opened=false,rotation=0,last=0,started=0,sample=0,drawn=0
  let fps=0,gap=0,stalls=0,skipped=0,problem='',generation=0
  const supported=typeof VideoDecoder==='function'
  function fail(e){
    problem=String(e.message||e)
    if(decoder?.state!=='closed')decoder?.close()
    decoder=null
  }
  function display(frame){
    try{
      const w=frame.displayWidth,h=frame.displayHeight
      if(w<1920||h<1080)return
      const swap=rotation%2
      if(canvas.width!==(swap?h:w)||canvas.height!==(swap?w:h)){
        canvas.width=swap?h:w;canvas.height=swap?w:h
      }
      ctx.setTransform(1,0,0,1,canvas.width/2,canvas.height/2)
      ctx.rotate(Math.PI*rotation/2)
      ctx.drawImage(frame,-w/2,-h/2)
      setup.hidden=true;canvas.hidden=false;problem=''
      const now=performance.now()
      if(last){gap=Math.max(gap,Math.round(now-last));if(now-last>160)stalls++}
      last=now;drawn++
      if(now-sample>=1000){fps=Math.round(1000*drawn/(now-sample));drawn=0;sample=now}
    }finally{frame.close()}
  }
  function consume(packet){
    const key=!!packet[0],data=packet.subarray(6)
    rotation=packet[1]%4
    if(!supported){problem='WebCodecs unavailable. Select WebRTC on Android.';return}
    if(decoder?.decodeQueueSize>4){skipped++;decoder.close();decoder=null}
    if(!decoder){
      if(!key)return
      // Annex B SPS: profile, constraint flags and level identify the codec.
      let codec='avc1.42e028'
      for(let i=2;i<data.length-4;i++){
        if(data[i-2]===0&&data[i-1]===0&&data[i]===1&&(data[i+1]&31)===7){
          codec='avc1.'+Array.from(data.subarray(i+2,i+5),n=>n.toString(16).padStart(2,'0')).join('')
          break
        }
      }
      decoder=new VideoDecoder({output:display,error:fail})
      decoder.configure({codec,optimizeForLatency:true,hardwareAcceleration:'no-preference'})
    }
    decoder.decode(new EncodedVideoChunk({type:key?'key':'delta',timestamp:Math.round(performance.now()*1000),data}))
  }
  async function open(){
    if(opened)return
    opened=true
    const current=++generation
    started=sample=performance.now();last=drawn=fps=gap=stalls=skipped=0;problem=''
    try{
      const response=await fetch('/feed',{headers:{'X-LensLink':'direct'},cache:'no-store'})
      if(!response.ok)throw Error('Receiver needs an update')
      if(current!==generation){await response.body.cancel();return}
      reader=response.body.getReader()
      let pending=new Uint8Array(0)
      while(current===generation){
        const {done,value}=await reader.read()
        if(done)break
        if(!pending.length)pending=value
        else{
          const joined=new Uint8Array(pending.length+value.length)
          joined.set(pending);joined.set(value,pending.length);pending=joined
        }
        while(pending.length>=4){
          const size=new DataView(pending.buffer,pending.byteOffset,4).getUint32(0)
          if(size<7||size>2097152)throw Error('Invalid video size')
          if(pending.length<size+4)break
          try{consume(pending.subarray(4,4+size))}catch(e){fail(e)}
          pending=pending.subarray(size+4)
        }
      }
    }catch(e){if(current===generation)fail(e)}
    finally{if(current===generation)close()}
  }
  function close(){
    if(!opened)return
    generation++;opened=false;reader?.cancel().catch(()=>{});reader=null
    if(decoder?.state!=='closed')decoder?.close()
    decoder=null;last=0;canvas.hidden=true
  }
  return {open,close,get active(){return opened},
    get frames(){return last&&performance.now()-last<1500?`${canvas.width} × ${canvas.height}`:''},
    get stats(){return {direct:true,supported,fps,gap,stalls,skipped,problem,codec:'H264'}},
    update(){message.textContent=problem||(performance.now()-started>4000&&!last?'No frames decoded. Select WebRTC on Android.':'Direct Wi-Fi · Starting camera…')}}
}
