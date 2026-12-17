package local.lenslink.camera;

import android.app.Activity;
import android.os.*;
import android.widget.*;
import android.view.*;
import android.graphics.drawable.GradientDrawable;
import android.net.wifi.WifiManager;
import android.text.InputType;
import android.content.pm.PackageManager;
import org.webrtc.*;
import org.json.JSONObject;
import java.util.*;
import java.util.concurrent.*;
import java.io.*;
import java.net.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import static java.nio.charset.StandardCharsets.UTF_8;
import static android.view.View.*;

public class CameraActivity extends Activity {
    static final int BLUE=0xff3767d9, INK=0xff152746, PAPER=0xffeef2f9, PANEL=0xe218202d, ICE=0xffbbdfff;
    boolean smooth;
    int maxBps(){return smooth?3200000:5200000;}
    WifiManager.WifiLock wifi;
    CameraEffects effects;
    final String[] styles={"Raw","Retro","B&W","Cinema"};
    final Button[] presets=new Button[4];
    int selected;
    Button rotate,mirror;
    String activeLens;
    CameraEnumerator devices;
    final Handler ui=new Handler(Looper.getMainLooper());
    final ExecutorService network=Executors.newSingleThreadExecutor();
    EditText address,code;
    TextView status,hint;
    Button flip,start,profile;
    CheckBox compatibility,legacy;
    DirectCamera directCamera;
    String ticket;
    long clockOffset;
    View login,live;
    final List<String> lenses=new ArrayList<>();
    int lens;
    EglBase egl;
    PeerConnectionFactory factory;
    SurfaceViewRenderer preview;
    CameraVideoCapturer camera;
    SurfaceTextureHelper texture;
    VideoSource source;
    VideoTrack track;
    Session session;

    int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    GradientDrawable box(int color){
        GradientDrawable d=new GradientDrawable();
        d.setColor(color); d.setCornerRadius(dp(14)); return d;
    }
    TextView label(String s,int size,int color){
        TextView t=new TextView(this); t.setText(s); t.setTextSize(size); t.setTextColor(color);
        t.setPadding(0,dp(7),0,dp(7)); return t;
    }
    Button button(String s,int bg,OnClickListener action){
        Button b=new Button(this); b.setText(s); b.setAllCaps(false); b.setTextSize(16);
        b.setBackground(box(bg)); b.setTextColor(-1); b.setOnClickListener(action);
        b.setPadding(dp(14),dp(12),dp(14),dp(12)); return b;
    }
    Button tool(LinearLayout bar,String text,OnClickListener action){
        Button b=button(text,PANEL,action);
        b.setPadding(dp(1),0,dp(1),0);b.setTextSize(13);b.setSingleLine();
        b.setMinWidth(0);b.setMinimumWidth(0);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(46),1);
        lp.setMargins(dp(3),dp(3),dp(3),dp(3));bar.addView(b,lp);
        return b;
    }
    void choose(int index){
        selected=index;
        if(effects!=null)effects.look=index;
        int[][] shades={{0xff3b5265,0xff202f40},{0xffa14b34,0xff532631},
                        {0xff63666e,0xff272932},{0xff186568,0xff533833}};
        for(int i=0;i<presets.length;i++){
            GradientDrawable tile=new GradientDrawable(GradientDrawable.Orientation.TL_BR,shades[i]);
            tile.setCornerRadius(dp(12));if(i==index)tile.setStroke(dp(2),ICE);
            presets[i].setBackground(tile);
            presets[i].setText((i==index?"✓ ":"")+styles[i]);
            presets[i].setSelected(i==index);
        }
    }
    void updateTransform(){
        rotate.setText(effects.rotation==0?"Rotate ↻":effects.rotation+"° ↻");
        mirror.setBackground(box(effects.mirror?BLUE:PANEL));
        mirror.setText(effects.mirror?"✓ Mirror":"Mirror");
        getPreferences(0).edit().putInt("angle:"+activeLens,effects.rotation)
            .putBoolean("mirror:"+activeLens,effects.mirror).apply();
    }
    void useLens(int index){
        lens=index;activeLens=lenses.get(index);
        effects.rotation=getPreferences(0).getInt("angle:"+activeLens,0);
        effects.mirror=getPreferences(0).getBoolean("mirror:"+activeLens,false);
        getPreferences(0).edit().putString("lens",activeLens).apply();
        updateTransform();
    }
    EditText field(String placeholder,boolean ip){
        EditText e=new EditText(this); e.setHint(placeholder); e.setBackground(box(-1));
        e.setSingleLine(); e.setPadding(dp(16),dp(14),dp(16),dp(14)); e.setTextColor(INK);
        e.setInputType(InputType.TYPE_CLASS_NUMBER|(ip?InputType.TYPE_NUMBER_FLAG_DECIMAL:0));
        if(ip)e.setKeyListener(android.text.method.DigitsKeyListener.getInstance("0123456789."));
        return e;
    }
    public void onCreate(Bundle saved){
        super.onCreate(saved);
        FrameLayout root=new FrameLayout(this);
        root.setFitsSystemWindows(true); root.setBackgroundColor(PAPER);
        ScrollView scroll=new ScrollView(this); login=scroll;
        LinearLayout form=new LinearLayout(this); form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(26),dp(28),dp(26),dp(24));
        TextView name=label("LensLink",36,INK); name.setTypeface(null,1);name.setLetterSpacing(-.04f);form.addView(name);
        form.addView(label("Camera 1.5    /    Full HD    /    Direct Wi-Fi",14,BLUE));
        form.addView(label("Join your Mac’s Wi-Fi, then enter the details shown in LensLink on your Mac.",16,INK));
        form.addView(label("Mac address (IPv4)",15,INK));
        address=field("Enter the Mac IP",true);
        address.setText(getPreferences(0).getString("ip","")); form.addView(address);
        form.addView(label("Pairing code",15,INK)); code=field("12 digits",false); form.addView(code);
        form.addView(label("1080p  ·  30 fps",16,BLUE));
        smooth=getPreferences(0).getBoolean("smooth",true);
        profile=button("",INK,v->{
            smooth=!smooth;getPreferences(0).edit().putBoolean("smooth",smooth).apply();
            showProfile();
        });
        showProfile();form.addView(profile);
        legacy=new CheckBox(this);legacy.setText("Use WebRTC instead of Direct Wi-Fi");
        form.addView(legacy);
        compatibility=new CheckBox(this);compatibility.setText("Use alternate camera driver");
        form.addView(compatibility);
        hint=label("Keep LensLink open while streaming.",15,INK); form.addView(hint);
        start=button("Start camera",BLUE,v->connect());form.addView(start);
        android.net.Uri link=getIntent().getData();
        if(link!=null&&"lenslink".equals(link.getScheme())&&"pair".equals(link.getHost())&&link.getPathSegments().size()==2){
            address.setText(link.getPathSegments().get(0));
            code.setText(link.getPathSegments().get(1));
            hint.setText("Mac details filled in. Tap Start camera to connect.");
        }
        scroll.addView(form);root.addView(scroll);
        FrameLayout stage=new FrameLayout(this);live=stage;stage.setBackgroundColor(0xff000000);
        preview=new SurfaceViewRenderer(this);stage.addView(preview);
        status=label("",13,ICE);status.setBackground(box(PANEL));status.setGravity(Gravity.CENTER);
        status.setPadding(dp(16),dp(8),dp(16),dp(8));
        FrameLayout.LayoutParams badge=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL);
        badge.topMargin=dp(12);stage.addView(status,badge);
        LinearLayout dock=new LinearLayout(this);dock.setOrientation(LinearLayout.VERTICAL);
        dock.setPadding(dp(9),dp(7),dp(9),dp(12));dock.setBackground(box(0xcc0b1019));
        LinearLayout looks=new LinearLayout(this),controls=new LinearLayout(this);
        dock.addView(looks);dock.addView(controls);
        for(int i=0;i<styles.length;i++){
            final int k=i;presets[k]=tool(looks,styles[k],v->choose(k));
        }
        choose(0);
        flip=tool(controls,"Flip",v->{
            if(camera==null||lenses.size()<2)return;
            flip.setEnabled(false);
            int next=(lens+1)%lenses.size();
            for(int i=1;i<lenses.size();i++){
                int candidate=(lens+i)%lenses.size();
                if(devices.isFrontFacing(lenses.get(candidate))!=devices.isFrontFacing(activeLens)){next=candidate;break;}
            }
            final int target=next;
            camera.switchCamera(new CameraVideoCapturer.CameraSwitchHandler(){
                public void onCameraSwitchDone(boolean front){ui.post(()->{if(effects!=null)useLens(target);flip.setEnabled(true);});}
                public void onCameraSwitchError(String e){ui.post(()->stop("Could not switch cameras. Start again."));}
            },lenses.get(next));
        });
        rotate=tool(controls,"Rotate ↻",v->{if(effects!=null){effects.rotation=(effects.rotation+90)%360;updateTransform();}});
        mirror=tool(controls,"Mirror",v->{if(effects!=null){effects.mirror=!effects.mirror;updateTransform();}});
        tool(controls,"■  Stop",v->stop("Camera stopped.")).setBackground(box(0xffb32d48));
        stage.addView(dock,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));
        live.setVisibility(GONE);root.addView(stage);setContentView(root);
    }
    String ip(){return address.getText().toString().trim();}
    void showProfile(){
        profile.setText(smooth?"Smooth  ·  3.2 Mbps    ⇄":"Detail  ·  5.2 Mbps    ⇄");
    }
    String pin(){return code.getText().toString().trim();}
    void alert(String message){
        hint.setTextColor(0xffa51f35);hint.setText(message);
        if(!isFinishing()&&!isDestroyed())new android.app.AlertDialog.Builder(this)
            .setTitle("LensLink").setMessage(message).setPositiveButton("OK",null).show();
    }
    void pending(boolean busy){
        start.setEnabled(!busy);address.setEnabled(!busy);code.setEnabled(!busy);
        legacy.setEnabled(!busy);
        start.setText(busy?"Checking connection…":"Start camera");
    }
    void connect(){
        if(!android.util.Patterns.IP_ADDRESS.matcher(ip()).matches()){
            alert("Enter the Mac IPv4 address shown on the dashboard, without http:// or :8765.");return;
        }
        if(!pin().matches("[0-9]{12}")){alert("Enter all 12 digits of the current Mac pairing code.");return;}
        pending(true);hint.setTextColor(BLUE);hint.setText("Checking "+ip()+"…");
        session=new Session();session.sync();
    }
    void verified(){
        pending(false);hint.setText("Paired. Opening camera…");
        getPreferences(0).edit().putString("ip",ip()).apply();
        if(checkSelfPermission("android.permission.CAMERA")!=PackageManager.PERMISSION_GRANTED){
            requestPermissions(new String[]{"android.permission.CAMERA"},1);return;
        }
        openCamera();
    }
    void openCamera(){
        try{
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            ((android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE))
                .hideSoftInputFromWindow(code.getWindowToken(),0);
            login.setVisibility(GONE);live.setVisibility(VISIBLE);
            if(factory==null){
                PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(getApplicationContext()).createInitializationOptions());
                egl=EglBase.create();
                factory=PeerConnectionFactory.builder()
                    .setVideoEncoderFactory(new DefaultVideoEncoderFactory(egl.getEglBaseContext(),true,false))
                    .setVideoDecoderFactory(new DefaultVideoDecoderFactory(egl.getEglBaseContext()))
                    .createPeerConnectionFactory();
                preview.init(egl.getEglBaseContext(),null);
                preview.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT);
                preview.disableFpsReduction();
                preview.setEnableHardwareScaler(true);
            }
            devices=!compatibility.isChecked()&&Camera2Enumerator.isSupported(this)?new Camera2Enumerator(this):new Camera1Enumerator(true);
            lenses.clear();lens=0;
            for(String n:devices.getDeviceNames()){
                List<CameraEnumerationAndroid.CaptureFormat> formats;
                try{formats=devices.getSupportedFormats(n);}catch(RuntimeException unsupported){continue;}
                if(formats==null)continue;
                for(CameraEnumerationAndroid.CaptureFormat f:formats){
                    if(f.width==1920&&f.height==1080){lenses.add(n);break;}
                }
            }
            if(lenses.isEmpty()){stop("No 1080p camera found. Toggle the alternate camera driver and retry.");return;}
            for(int i=0;i<lenses.size();i++)if(devices.isFrontFacing(lenses.get(i))){lens=i;break;}
            int saved=lenses.indexOf(getPreferences(0).getString("lens",""));
            if(saved>=0)lens=saved;
            String name=lenses.get(lens);
            flip.setEnabled(true);flip.setVisibility(lenses.size()>1?VISIBLE:GONE);
            camera=devices.createCapturer(name,new CameraVideoCapturer.CameraEventsHandler(){
                void error(){ui.post(()->{if(camera!=null)stop("Camera unavailable. Close other camera apps and retry.");});}
                public void onCameraError(String s){error();}
                public void onCameraDisconnected(){error();}
                public void onCameraFreezed(String s){error();}
                public void onCameraOpening(String s){}
                public void onCameraClosed(){}
                public void onFirstFrameAvailable(){}
            });
            texture=SurfaceTextureHelper.create("LensLink",egl.getEglBaseContext());
            CapturerObserver output;
            if(!legacy.isChecked()){
                status.setText("Starting Direct Wi-Fi…");
                Session owner=session;
                directCamera=new DirectCamera(preview,(text,failed)->ui.post(()->{
                    if(session!=owner)return;
                    if(failed)stop(text);else status.setText(text);
                }));
                directCamera.start(egl.getEglBaseContext(),maxBps(),ip(),pin(),ticket);
                output=directCamera;
            }else{
                source=factory.createVideoSource(false);
                output=source.getCapturerObserver();
            }
            effects=new CameraEffects(output,texture.getHandler(),()->ui.post(()->{
                choose(0);Toast.makeText(this,"Filter unavailable. Using Raw.",Toast.LENGTH_LONG).show();
            }));
            effects.look=selected;useLens(lens);
            camera.initialize(texture,this,effects);
            try{
                WifiManager mgr=(WifiManager)getApplicationContext().getSystemService(WIFI_SERVICE);
                wifi=mgr.createWifiLock(Build.VERSION.SDK_INT>=29?WifiManager.WIFI_MODE_FULL_LOW_LATENCY:WifiManager.WIFI_MODE_FULL_HIGH_PERF,"LensLink:camera");
                wifi.acquire();
            }catch(RuntimeException ignored){wifi=null;}
            camera.startCapture(1920,1080,30);
            if(directCamera==null){
                track=factory.createVideoTrack("camera",source);track.addSink(preview);
                negotiate();
            }
        }catch(Exception|LinkageError ex){stop("Full HD startup failed. Toggle the alternate camera driver. "+ex);}
    }
    public void onRequestPermissionsResult(int request,String[] permissions,int[] results){
        if(results.length>0&&results[0]==0)openCamera();
        else alert("Allow camera access in Android Settings to stream.");
    }
    void negotiate(){
        if(session!=null)session.close();
        status.setText("Connecting to Mac…");
        session=new Session();session.start();
    }
    void stop(String reason){
        if(wifi!=null&&wifi.isHeld())wifi.release();
        wifi=null;
        if(session!=null){session.close();session=null;}
        if(camera!=null){camera.dispose();camera=null;}
        if(directCamera!=null){directCamera.close();directCamera=null;preview.clearImage();}
        if(track!=null){track.removeSink(preview);track.dispose();track=null;preview.clearImage();}
        if(source!=null){source.dispose();source=null;}
        if(effects!=null){effects.release();effects=null;}
        if(texture!=null){texture.dispose();texture=null;}
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        live.setVisibility(GONE);login.setVisibility(VISIBLE);pending(false);
        if(reason.startsWith("Camera stopped"))hint.setText(reason);
        else alert(reason);
    }
    protected void onStop(){if(session!=null)stop("Camera stopped in background.");super.onStop();}
    protected void onDestroy(){
        network.shutdownNow();
        if(factory!=null){preview.release();factory.dispose();egl.release();}
        super.onDestroy();
    }

    class Session implements PeerConnection.Observer,SdpObserver {
        final String id=UUID.randomUUID().toString(),host=ip(),key=pin();
        final boolean wantDirect=!legacy.isChecked();
        PeerConnection peer;
        RtpSender sender;
        boolean answered,posted,started;
        int errors;
        void start(){
            PeerConnection.RTCConfiguration config=new PeerConnection.RTCConfiguration(Collections.emptyList());
            config.sdpSemantics=PeerConnection.SdpSemantics.UNIFIED_PLAN;
            config.enableDscp=true;
            peer=factory.createPeerConnection(config,this);
            sender=peer.addTrack(track,Collections.singletonList("lens"));
            // Set preference on the offer too, so older OBS receivers use it.
            List<RtpCapabilities.CodecCapability> codecs=new ArrayList<>(factory.getRtpSenderCapabilities(MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO).codecs);
            codecs.sort(Comparator.comparingInt(c->"H264".equalsIgnoreCase(c.name)?0:"VP8".equalsIgnoreCase(c.name)?1:2));
            peer.getTransceivers().get(0).setCodecPreferences(codecs);
            peer.setBitrate(500000,smooth?2200000:3400000,maxBps());
            preferResolution();
            peer.setLocalDescription(this);
            ui.postDelayed(this::publish,2500);
        }
        void preferResolution(){
            RtpParameters p=sender.getParameters();
            p.degradationPreference=RtpParameters.DegradationPreference.MAINTAIN_RESOLUTION;
            for(RtpParameters.Encoding enc:p.encodings){
                enc.scaleResolutionDownBy=1.0;
                enc.maxBitrateBps=maxBps();
                enc.maxFramerate=30;
            }
            if(!sender.setParameters(p)&&answered)stop("Could not lock 1080p. Restart the camera.");
        }
        void close(){if(peer!=null){peer.dispose();peer=null;}}
        String encoding="";
        void inspectEncoder(){
            peer.getStats(report->{
                Map<String,RTCStats> all=report.getStatsMap();
                for(RTCStats item:all.values()){
                    if(!"outbound-rtp".equals(item.getType()))continue;
                    Map<String,Object> values=item.getMembers();
                    if(!"video".equals(values.get("kind")))continue;
                    Object fps=values.get("framesPerSecond");
                    RTCStats codec=all.get(values.get("codecId"));
                    String name=codec==null?"":String.valueOf(codec.getMembers().get("mimeType")).replace("video/","");
                    String line=name+(fps instanceof Number?"  ·  "+Math.round(((Number)fps).doubleValue())+" fps":"");
                    ui.post(()->{if(session==this)encoding=line;});
                }
            });
        }
        void publish(){
            if(session!=this||started)return;
            if(peer.getLocalDescription()==null){stop("No video connection. Check Wi-Fi and retry.");return;}
            started=true;sync();
        }
        String sign(String body)throws Exception{
            Mac m=Mac.getInstance("HmacSHA256");m.init(new SecretKeySpec(key.getBytes(UTF_8),"HmacSHA256"));
            StringBuilder out=new StringBuilder();
            for(byte b:m.doFinal(body.getBytes(UTF_8)))out.append(Integer.toHexString(256+(b&255)).substring(1));
            return out.toString();
        }
        void sync(){
            if(session!=this)return;
            boolean check=peer==null;
            String offer=posted||check?null:peer.getLocalDescription().description;
            network.execute(()->{
                HttpURLConnection conn=null;
                try{
                    String base="http://"+host+":8765";
                    if(check){
                        conn=(HttpURLConnection)new URL(base+"/clock").openConnection(Proxy.NO_PROXY);
                        conn.setConnectTimeout(3000);conn.setReadTimeout(3000);conn.setInstanceFollowRedirects(false);
                        if(conn.getResponseCode()==404)clockOffset=0;
                        else try(BufferedReader reader=new BufferedReader(new InputStreamReader(conn.getInputStream(),UTF_8))){
                            clockOffset=new JSONObject(reader.readLine()).getLong("time")-System.currentTimeMillis();
                        }
                        conn.disconnect();
                    }
                    String nonce=UUID.randomUUID().toString();
                    String body=new JSONObject().put("id",id).put("nonce",nonce).put("time",System.currentTimeMillis()+clockOffset).put("check",check)
                        .put("offer",offer).put("reset",answered).put("wantDirect",wantDirect).toString();
                    conn=(HttpURLConnection)new URL(base+"/phone").openConnection(Proxy.NO_PROXY);
                    conn.setConnectTimeout(2200);conn.setReadTimeout(2400);conn.setInstanceFollowRedirects(false);
                    conn.setRequestMethod("POST");conn.setDoOutput(true);conn.setRequestProperty("X-Proof",sign("phone:"+body));
                    try(OutputStream out=conn.getOutputStream()){out.write(body.getBytes(UTF_8));}
                    int result=conn.getResponseCode();
                    if(result==403||result==409){
                        ui.post(()->{if(session==this)stop(result==403?"Check the pairing code on your Mac.":"Set both devices to automatic time.");});return;
                    }
                    ByteArrayOutputStream bytes=new ByteArrayOutputStream();
                    try(InputStream in=conn.getInputStream()){
                        byte[] buf=new byte[4096];int n;
                        while((n=in.read(buf))!=-1){bytes.write(buf,0,n);if(bytes.size()>65536)throw new IOException();}
                    }
                    String data=bytes.toString("UTF-8");
                    if(!sign("mac:"+data).equals(conn.getHeaderField("X-Proof")))throw new IOException();
                    JSONObject reply=new JSONObject(data);
                    if(!nonce.equals(reply.getString("nonce")))throw new IOException();
                    ui.post(()->{
                        if(session!=this)return;
                        if(!check){accept(reply);return;}
                        ticket=reply.optString("ticket","");
                        if(wantDirect&&!ticket.matches("[a-f0-9]{48}")){
                            stop("Restart LensLink 1.5 on your Mac to enable Direct Wi-Fi.");return;
                        }
                        verified();
                    });
                }catch(Exception e){ui.post(()->{
                    if(session!=this)return;
                    if(check||(++errors>=6&&peer.connectionState()!=PeerConnection.PeerConnectionState.CONNECTED)){
                        stop("Cannot reach LensLink at "+host+". Check Wi-Fi and restart the Mac receiver. "+e.getClass().getSimpleName());return;
                    }
                    status.setText("Trying to reconnect…");ui.postDelayed(this::sync,600);
                });}finally{if(conn!=null)conn.disconnect();}
            });
        }
        void accept(JSONObject data){
            if(session!=this)return;
            if(data.optBoolean("restart")){negotiate();return;}
            if(!posted)getPreferences(0).edit().putString("ip",host).apply();
            posted=true;errors=0;
            if(!answered&&!data.isNull("answer")){
                answered=true;
                peer.setRemoteDescription(this,new SessionDescription(SessionDescription.Type.ANSWER,data.optString("answer")));
            }
            boolean connected=peer.connectionState()==PeerConnection.PeerConnectionState.CONNECTED;
            String frames=data.optString("frames","");
            if(connected)inspectEncoder();
            status.setText(!data.optBoolean("obs")?"Paired · Open the OBS Browser Source":connected&&!frames.isEmpty()?"OBS  ·  "+frames+"  ·  "+encoding:"Paired · Waiting for video…");
            ui.postDelayed(this::sync,connected?1200:450);
        }
        public void onIceGatheringChange(PeerConnection.IceGatheringState s){
            if(s==PeerConnection.IceGatheringState.COMPLETE)ui.post(this::publish);
        }
        public void onIceConnectionChange(PeerConnection.IceConnectionState s){
            if(s==PeerConnection.IceConnectionState.FAILED)ui.post(()->{if(session==this)negotiate();});
        }
        public void onSetFailure(String e){ui.post(()->{if(session==this)stop("Video setup failed. Refresh the OBS source and retry.");});}
        public void onCreateFailure(String e){onSetFailure(e);}
        public void onCreateSuccess(SessionDescription s){}
        public void onSetSuccess(){ui.post(()->{if(session==this&&answered)preferResolution();});}
        public void onSignalingChange(PeerConnection.SignalingState s){}
        public void onIceConnectionReceivingChange(boolean b){}
        public void onIceCandidate(IceCandidate c){}
        public void onIceCandidatesRemoved(IceCandidate[] c){}
        public void onAddStream(MediaStream m){}
        public void onRemoveStream(MediaStream m){}
        public void onDataChannel(DataChannel d){}
        public void onRenegotiationNeeded(){}
    }
}
