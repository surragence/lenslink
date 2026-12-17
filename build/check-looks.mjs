import {chromium} from 'playwright'
import {readFileSync} from 'node:fs'
import assert from 'node:assert/strict'
const src=readFileSync('android/LensDrawer.java','utf8').split('FRAGMENT =')[1].split('private static final class')[0]
const shader=[...src.matchAll(/"[^"]*"/g)].map(m=>JSON.parse(m[0])).join('')
const browser=await chromium.launch({args:['--enable-unsafe-swiftshader']})
try{
 const page=await browser.newPage()
 const samples=await page.evaluate(shader=>{
   const gl=document.createElement('canvas').getContext('webgl')
   const program=gl.createProgram()
   for(const [type,code] of [[gl.VERTEX_SHADER,'attribute vec2 p;void main(){gl_Position=vec4(p,0.,1.);}'],
     [gl.FRAGMENT_SHADER,'precision mediump float;\n'+shader.replace('sample(tc)','vec4(.69,.48,.25,1.)')]]){
     const s=gl.createShader(type)
     gl.shaderSource(s,code);gl.compileShader(s)
     if(!gl.getShaderParameter(s,gl.COMPILE_STATUS))throw Error(gl.getShaderInfoLog(s))
     gl.attachShader(program,s)
   }
   gl.linkProgram(program);gl.useProgram(program)
   const pos=gl.getAttribLocation(program,'p')
   gl.bindBuffer(gl.ARRAY_BUFFER,gl.createBuffer())
   gl.bufferData(gl.ARRAY_BUFFER,new Float32Array([-1,-1,3,-1,-1,3]),gl.STATIC_DRAW)
   gl.vertexAttribPointer(pos,2,gl.FLOAT,false,0,0);gl.enableVertexAttribArray(pos)
   return [0,1,2,3].map(i=>{
     gl.uniform1i(gl.getUniformLocation(program,'uLook'),i)
     gl.drawArrays(gl.TRIANGLES,0,3)
     const pixel=new Uint8Array(4)
     gl.readPixels(4,4,1,1,gl.RGBA,gl.UNSIGNED_BYTE,pixel)
     return [...pixel]
   })
 },shader)
 assert.equal(new Set(samples.map(String)).size,4)
 assert.equal(new Set(samples[2].slice(0,3)).size,1)
 assert.ok(samples.every(x=>x[3]===255))
 console.log('Looks: raw, retro, monochrome, cinema',samples)
}finally{await browser.close()}
