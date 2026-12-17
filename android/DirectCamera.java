package local.lenslink.camera;

import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Surface;
import org.webrtc.*;
import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.util.concurrent.*;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import static java.nio.charset.StandardCharsets.UTF_8;

/** A camera surface feeding a real-time AVC encoder. No WebRTC peer or RTP pacing. */
final class DirectCamera implements CapturerObserver {
    interface Listener { void update(String text,boolean failed); }
    private final Listener listener;
    private final SurfaceViewRenderer preview;
    private final EglRenderer renderer=new EglRenderer("Direct");
    private final ArrayBlockingQueue<byte[]> queue=new ArrayBlockingQueue<>(3);
    private final Socket socket=new Socket(Proxy.NO_PROXY);
    private final MediaCodec codec;
    private Surface surface;
    private Thread drain,writer;
    private volatile boolean closed;
    private volatile int orientation;
    private boolean initialized;
    private String ticket,host;
    private SecretKeySpec key;

    DirectCamera(SurfaceViewRenderer preview,Listener listener)throws IOException{
        this.preview=preview;this.listener=listener;
        codec=MediaCodec.createEncoderByType("video/avc");
    }
    void start(EglBase.Context context,int bitrate,String ip,String pin,String token)throws Exception{
        ticket=token;host=ip;
        Mac hmac=Mac.getInstance("HmacSHA256");
        hmac.init(new SecretKeySpec(pin.getBytes(UTF_8),"HmacSHA256"));
        key=new SecretKeySpec(hmac.doFinal(("direct:"+ticket).getBytes(UTF_8)),"AES");
        MediaFormat f=MediaFormat.createVideoFormat("video/avc",1920,1080);
        f.setInteger(MediaFormat.KEY_COLOR_FORMAT,MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
        f.setInteger(MediaFormat.KEY_BIT_RATE,bitrate);
        f.setInteger(MediaFormat.KEY_BITRATE_MODE,MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR);
        f.setInteger(MediaFormat.KEY_PROFILE,MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline);
        f.setInteger(MediaFormat.KEY_FRAME_RATE,30);
        f.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL,1);
        f.setInteger(MediaFormat.KEY_PRIORITY,0);
        if(android.os.Build.VERSION.SDK_INT>=29)f.setInteger(MediaFormat.KEY_MAX_B_FRAMES,0);
        codec.configure(f,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);
        surface=codec.createInputSurface();codec.start();
        renderer.init(context,EglBase.CONFIG_RECORDABLE,new GlRectDrawer(),true);
        initialized=true;renderer.createEglSurface(surface);
        writer=new Thread(this::send,"LensLink Wi-Fi");
        drain=new Thread(this::encode,"LensLink AVC");
        writer.start();drain.start();
    }
    public void onCapturerStarted(boolean success){}
    public void onCapturerStopped(){}
    public void onFrameCaptured(VideoFrame frame){
        if(closed)return;
        orientation=frame.getRotation()/90;
        // Preserve 1920x1080 even in portrait. The receiver rotates at display.
        renderer.onFrame(new VideoFrame(frame.getBuffer(),0,frame.getTimestampNs()));
        preview.onFrame(frame);
    }
    private static byte[] config(MediaFormat format)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        for(String name:new String[]{"csd-0","csd-1"}){
            ByteBuffer b=format.getByteBuffer(name);
            if(b!=null){
                byte[] copy=new byte[b.remaining()];b.duplicate().get(copy);out.write(copy);
            }
        }
        return out.toByteArray();
    }
    private void encode(){
        MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
        byte[] headers=new byte[0];
        boolean needKey=true;
        long last=SystemClock.elapsedRealtime();
        int frames=0;
        try{
            while(!closed){
                int index=codec.dequeueOutputBuffer(info,20000);
                if(index==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){headers=config(codec.getOutputFormat());continue;}
                if(index<0)continue;
                try{
                    if(info.size==0||(info.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)!=0)continue;
                    boolean idr=(info.flags&MediaCodec.BUFFER_FLAG_KEY_FRAME)!=0;
                    if(needKey&&!idr)continue;
                    ByteBuffer b=codec.getOutputBuffer(index);
                    b.position(info.offset);b.limit(info.offset+info.size);
                    ByteBuffer record=ByteBuffer.allocate(6+info.size+(idr?headers.length:0));
                    record.put((byte)(idr?1:0)).put((byte)orientation).putInt((int)SystemClock.elapsedRealtime());
                    if(idr)record.put(headers);
                    record.put(b);
                    needKey=false;
                    if(!queue.offer(record.array())){
                        // A blocked socket cannot stall camera capture. Resume at
                        // an independent picture, never a dependent delta frame.
                        queue.clear();needKey=true;
                        Bundle params=new Bundle();params.putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME,0);
                        codec.setParameters(params);
                    }
                    frames++;
                    long now=SystemClock.elapsedRealtime();
                    if(now-last>=1000){
                        listener.update("Direct Wi-Fi  ·  1080p  ·  "+Math.round(frames*1000f/(now-last))+" fps",false);
                        frames=0;last=now;
                    }
                }finally{codec.releaseOutputBuffer(index,false);}
            }
        }catch(Exception e){if(!closed)listener.update("Direct encoder stopped. Try WebRTC. "+e.getClass().getSimpleName(),true);}
    }
    private void send(){
        try{
            socket.setTcpNoDelay(true);socket.setSendBufferSize(49152);
            socket.connect(new InetSocketAddress(host,8765),3000);
            DataOutputStream out=new DataOutputStream(new BufferedOutputStream(socket.getOutputStream(),32768));
            out.writeBytes("POST /uplink HTTP/1.1\r\nHost: "+host+":8765\r\nX-Session: "+ticket+
                "\r\nTransfer-Encoding: chunked\r\nContent-Type: application/octet-stream\r\nConnection: close\r\n\r\n");
            out.flush();
            Cipher aes=Cipher.getInstance("AES/GCM/NoPadding");
            int sequence=0;
            while(!closed){
                byte[] record=queue.take();
                byte[] iv=ByteBuffer.allocate(12).putInt(8,sequence++).array();
                aes.init(Cipher.ENCRYPT_MODE,key,new GCMParameterSpec(128,iv));
                byte[] encrypted=aes.doFinal(record);
                out.writeBytes(Integer.toHexString(encrypted.length+4)+"\r\n");
                out.writeInt(encrypted.length);out.write(encrypted);out.writeBytes("\r\n");out.flush();
            }
        }catch(Exception e){if(!closed)listener.update("Direct Wi-Fi connection lost. Check the Mac receiver and reconnect.",true);}
    }
    void close(){
        closed=true;
        try{socket.close();}catch(IOException ignored){}
        if(writer!=null)writer.interrupt();
        if(drain!=null)try{drain.join(500);}catch(InterruptedException ignored){}
        if(initialized)renderer.release();
        codec.release();
        if(surface!=null)surface.release();
    }
}
