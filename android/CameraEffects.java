package local.lenslink.camera;

import org.webrtc.*;
import android.opengl.GLES20;
import android.os.Handler;
import android.os.Looper;
import android.graphics.Matrix;

/** Runs on SurfaceTextureHelper's camera GL thread. No pixel reads or CPU copies. */
final class CameraEffects implements CapturerObserver {
    volatile int look, rotation;
    volatile boolean mirror;
    final CapturerObserver output;
    final Handler thread;
    final Runnable onFailure;
    final float[] identity=new float[16];
    GlTextureFrameBuffer target;
    LensDrawer drawer;
    boolean retired,inUse;
    CameraEffects(CapturerObserver output, Handler thread,Runnable onFailure){
        this.output=output;this.thread=thread;this.onFailure=onFailure;
        android.opengl.Matrix.setIdentityM(identity,0);
    }
    public void onCapturerStarted(boolean ok){output.onCapturerStarted(ok);}
    public void onCapturerStopped(){output.onCapturerStopped();}
    public void onFrameCaptured(VideoFrame frame){
        int mode=look, angle=(frame.getRotation()+rotation)%360;
        boolean flip=mirror;
        if(mode==0&&!flip&&angle==frame.getRotation()){output.onFrameCaptured(frame);return;}
        VideoFrame.Buffer original=frame.getBuffer(),buffer=original;
        if(original instanceof TextureBufferImpl){
            TextureBufferImpl input=(TextureBufferImpl)original;
            if(mode!=0){
                try{buffer=grade(input,mode);}
                catch(RuntimeException e){
                    android.util.Log.e("LensLink","Camera shader",e);
                    look=0;onFailure.run();buffer=original;
                }
            }
            if(flip){
                Matrix m=new Matrix();
                if(angle%180==0)m.setScale(-1,1,.5f,.5f);
                else m.setScale(1,-1,.5f,.5f);
                VideoFrame.Buffer flipped=((TextureBufferImpl)buffer).applyTransformMatrix(m,buffer.getWidth(),buffer.getHeight());
                if(buffer!=original)buffer.release();
                buffer=flipped;
            }
        }
        try{output.onFrameCaptured(new VideoFrame(buffer,angle,frame.getTimestampNs()));}
        finally{if(buffer!=original)buffer.release();}
    }
    private VideoFrame.Buffer grade(TextureBufferImpl input,int mode){
        if(Looper.myLooper()!=thread.getLooper()||input.getType()!=VideoFrame.TextureBuffer.Type.OES||inUse)
            throw new IllegalStateException("No camera GL texture");
        if(drawer==null)drawer=new LensDrawer();
        if(target==null)target=new GlTextureFrameBuffer(GLES20.GL_RGBA);
        target.setSize(input.getWidth(),input.getHeight());
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER,target.getFrameBufferId());
        try{
            drawer.render(mode,input,identity);
            GLES20.glFlush();
        }finally{GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER,0);}
        // Retaining the source prevents SurfaceTextureHelper delivering another
        // frame until the preview and encoder both finish reading this texture.
        TextureBufferImpl rgb=new TextureBufferImpl(input.getWidth(),input.getHeight(),
            VideoFrame.TextureBuffer.Type.RGB,target.getTextureId(),new Matrix(input.getTransformMatrix()),
            thread,input.getYuvConverter(),()->thread.post(()->{
                inUse=false;
                if(retired)destroy();
                input.release();
            }));
        inUse=true;input.retain();
        return rgb;
    }
    void release(){thread.post(()->{retired=true;if(!inUse)destroy();});}
    private void destroy(){
        if(drawer!=null)drawer.dispose();
        if(target!=null)target.release();
    }
}
