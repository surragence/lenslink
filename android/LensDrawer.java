package org.webrtc;

import android.opengl.GLES20;

/** Uses the same OES and RGB shader setup as WebRTC's own GlRectDrawer. */
public final class LensDrawer extends GlGenericDrawer {
    private static final String FRAGMENT =
        "uniform int uLook;\nuniform float uSeed;\n"+
        "vec3 curve(vec3 v,vec3 a,vec3 b,vec3 c,vec3 d,vec3 e){"+
        "vec3 x=clamp(v,0.0,1.0)*4.0;"+
        "return a+(b-a)*min(x,1.0)+(c-b)*clamp(x-1.0,0.0,1.0)"+
        "+(d-c)*clamp(x-2.0,0.0,1.0)+(e-d)*max(x-3.0,0.0);}"+
        "void main(){vec3 rgb=sample(tc).rgb;float y=dot(rgb,vec3(.2126,.7152,.0722));"+
        "if(uLook==1){"+
        "rgb=curve(mix(vec3(y),rgb,.80),vec3(.09,.06,.08),vec3(.32,.26,.22),"+
        "vec3(.62,.49,.39),vec3(.87,.74,.59),vec3(1.,.94,.81));"+
        "highp vec2 p=floor(gl_FragCoord.xy/1.65)+uSeed;"+
        "highp float noise=fract(52.982*fract(dot(p,vec2(.06711056,.00583715))));"+
        "rgb+=(noise-.5)*.065;"+
        "}else if(uLook==2){rgb=vec3(smoothstep(-.06,1.06,y));"+
        "}else if(uLook==3){"+
        "rgb=curve(mix(vec3(y),rgb,.91),vec3(.012,.04,.063),vec3(.17,.24,.27),"+
        "vec3(.51,.49,.46),vec3(.83,.76,.68),vec3(1.,.965,.88));}"+
        "gl_FragColor=vec4(rgb,1.);}\n";
    private static final class Params implements ShaderCallbacks {
        int look,mode,seed;
        public void onNewShader(GlShader shader){
            mode=shader.getUniformLocation("uLook");
            seed=shader.getUniformLocation("uSeed");
        }
        public void onPrepareShader(GlShader shader,float[] matrix,int w,int h,int vw,int vh){
            GLES20.glUniform1i(mode,look);
            GLES20.glUniform1f(seed,(android.os.SystemClock.uptimeMillis()/90)%256);
        }
    }
    private final Params params;
    private LensDrawer(Params p){super(FRAGMENT,p);params=p;}
    public LensDrawer(){this(new Params());}
    public void render(int look,VideoFrame.TextureBuffer input,float[] identity){
        params.look=look;
        int w=input.getWidth(),h=input.getHeight();
        drawOes(input.getTextureId(),identity,w,h,0,0,w,h);
    }
    public void dispose(){release();}
}
