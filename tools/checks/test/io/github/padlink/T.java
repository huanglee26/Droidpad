package io.github.padlink;
import java.awt.image.BufferedImage; import java.util.*; import android.view.MotionEvent;
/** Runs the real app code against the stand-in Android classes in ../stub. See HANDOVER.md. */
public class T {
 static int fails=0; static void ok(boolean b,String m){ if(!b){fails++;System.out.println("FAIL "+m);} }
 static MotionEvent ev(int a,int i,float... xy){ MotionEvent e=new MotionEvent(); e.a=a;e.i=i;int n=xy.length/2;e.id=new int[n];e.x=new float[n];e.y=new float[n];for(int k=0;k<n;k++){e.id[k]=k;e.x[k]=xy[2*k];e.y[k]=xy[2*k+1];}return e;}
 static PadLayout.Item k(PadLayout K,int code){return K.items.stream().filter(z->z.kind==PadLayout.KEY&&z.mask==code).findFirst().get();}
 static void d(PadView v,PadLayout.Item i){v.onTouchEvent(ev(0,0,i.x,i.y));} static void u(PadView v,PadLayout.Item i){v.onTouchEvent(ev(1,0,i.x,i.y));}
 static void keys(PadLayout L,PadView v,PadState g,int[] s,String nm,String w) throws Exception { PadLayout K=new PadLayout(PadLayout.KEYBOARD,0,s[0],s[1],true);
  var tg=L.items.stream().filter(z->z.kind==PadLayout.TOGGLE).findFirst().get(); d(v,tg);u(v,tg); ok(!v.controllerShown(),w+" opens");
  for(var i:K.items) if(i.kind==PadLayout.KEY){ d(v,i); ok(i.mask>=0xE0?g.mods==1<<(i.mask-0xE0)&&g.keys==0:g.keys==i.mask&&g.mods==0,w+" key "+i.label); u(v,i); ok(g.keys==0,"up"); if(g.mods!=0){ok(i.mask>=0xE0&&i.mask!=0xE3,"latch "+i.label);d(v,i);u(v,i);} ok(g.mods==0,w+" unlatch "+i.label);}
  var sh=k(K,0xE1);var a=k(K,4);var win=k(K,0xE3);var dd=k(K,7);
  d(v,sh);u(v,sh);d(v,a);ok(g.mods==2&&g.keys==4,"shift+a");u(v,a);ok(g.mods==0&&g.keys==0,"shift freed");
  v.onTouchEvent(ev(0,0,win.x,win.y));v.onTouchEvent(ev(5,1,win.x,win.y,dd.x,dd.y));ok(g.mods==8&&g.keys==7,"win+d");v.onTouchEvent(ev(6,1,win.x,win.y,dd.x,dd.y));v.onTouchEvent(ev(1,0,win.x,win.y));ok(g.mods==0&&g.keys==0,"win+d end");
  v.onTouchEvent(ev(0,0,sh.x,sh.y));v.onTouchEvent(ev(5,1,sh.x,sh.y,a.x,a.y));v.onTouchEvent(ev(6,1,sh.x,sh.y,a.x,a.y));ok(g.mods==2,"shift still held");v.onTouchEvent(ev(1,0,sh.x,sh.y));ok(g.mods==0,"held shift must not latch");
  mouse(K,v,g,3,w+" kb"); gest(K,v,g,w+" kb");
  PadLayout O=new PadLayout(PadLayout.TOUCH,0,s[0],s[1],true); var to=K.items.stream().filter(z->z.kind==PadLayout.TOGGLE&&z.mask==2).findFirst().get(); d(v,to);u(v,to); mouse(O,v,g,4,w+" full"); gest(O,v,g,w+" full");
  for(var i:O.items) if(i.kind==PadLayout.CLICK){d(v,i);ok(g.mouse==i.mask,w+" click "+i.label);u(v,i);ok(g.mouse==0,w+" unclick");}
  if(nm.equals("xbox")&&s[0]==2400) shot(v,s,"touch2400");
  var bk=O.items.stream().filter(z->z.kind==PadLayout.TOGGLE&&z.mask==1).findFirst().get(); d(v,bk);u(v,bk);
  if(nm.equals("xbox")&&(s[0]==2400||s[0]==1280||s[0]==2048)){d(v,sh);u(v,sh);d(v,a);v.setStatus(Link.Status.CONNECTED,"Bluetooth  LIVING ROOM PC");BufferedImage im=new BufferedImage(s[0],s[1],1);var q=im.createGraphics();q.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING,java.awt.RenderingHints.VALUE_ANTIALIAS_ON);v.onDraw(new android.graphics.Canvas(q));javax.imageio.ImageIO.write(im,"png",new java.io.File(System.getProperty("shots")+"/kb"+s[0]+".png"));u(v,a);}
  var c=K.items.stream().filter(z->z.kind==PadLayout.TOGGLE&&z.mask==0).findFirst().get(); d(v,a);d(v,c);u(v,c); ok(v.controllerShown()&&g.keys==0&&g.mods==0,w+" closes");
 }
 static void shot(PadView v,int[] s,String f) throws Exception{BufferedImage im=new BufferedImage(s[0],s[1],1);var q=im.createGraphics();q.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING,java.awt.RenderingHints.VALUE_ANTIALIAS_ON);v.onDraw(new android.graphics.Canvas(q));javax.imageio.ImageIO.write(im,"png",new java.io.File(System.getProperty("shots")+"/"+f+".png"));}
 static float[] at(float x,float y,int n,float gap){float[] r=new float[2*n];for(int i=0;i<n;i++){r[2*i]=x+i*gap;r[2*i+1]=y;}return r;}
 static void fing(PadView v,float x,float y,int n,float gap,boolean down){ for(int i=down?0:n-1;down?i<n:i>=0;i+=down?1:-1){ if(down) v.onTouchEvent(ev(i==0?0:5,i,at(x,y,i+1,gap))); else v.onTouchEvent(ev(i==0?1:6,i,at(x,y,i+1,gap))); } }
 static void gest(PadLayout L,PadView v,PadState g,String w){ var p=L.items.stream().filter(z->z.kind==PadLayout.TOUCHPAD).findFirst().get(); float u=L.unit,x=p.x-9*u,y=p.y; adv(5000);
  int[][] sw={{3,0,-1,8,0x2B},{3,0,1,8,7},{3,1,0,4,0x2B},{3,-1,0,6,0x2B},{4,-1,0,9,0x4F},{4,1,0,9,0x50}};
  for(int[] t:sw){ int a=g.mx,b=g.my,c=g.wheel,e=g.pan; fing(v,x,y,t[0],6*u,true); for(int k=1;k<=8;k++) v.onTouchEvent(ev(2,0,at(x+k*u*t[1],y+k*u*t[2],t[0],6*u)));
   ok(g.mods==t[3]&&g.keys==t[4],w+" swipe "+t[0]+t[1]+t[2]+" "+g.mods+"/"+g.keys); v.runQ(); ok(g.mods==0&&g.keys==0,w+" swipe end"); for(int k=9;k<=12;k++) v.onTouchEvent(ev(2,0,at(x+k*u*t[1],y+k*u*t[2],t[0],6*u))); ok(g.keys==0,"one shot"); fing(v,x,y,t[0],6*u,false); v.runQ(); ok(g.mouse==0&&g.mods==0&&g.mx==a&&g.my==b&&g.wheel==c&&g.pan==e,w+" swipe clean"); adv(5000);}
  fing(v,x,y,3,6*u,true);adv(80);fing(v,x,y,3,6*u,false);ok(g.mouse==4,w+" middle "+g.mouse);v.runQ();ok(g.mouse==0,"middle end");adv(5000);
  int z=g.wheel,q=g.pan;fing(v,x,y,2,8*u,true);for(int k=1;k<=10;k++)v.onTouchEvent(ev(2,0,x-k*u*.5f,y,x+8*u+k*u*.5f,y));ok(g.mods==1&&g.wheel-z>=120&&g.pan==q,w+" pinch "+g.mods+" "+(g.wheel-z));fing(v,x,y,2,8*u,false);ok(g.mods==1,"ctrl lingers");v.runQ();ok(g.mods==0&&g.mouse==0,w+" pinch end");adv(5000);
  z=g.wheel;q=g.pan;fing(v,x,y,2,8*u,true);for(int k=1;k<=8;k++)v.onTouchEvent(ev(2,0,at(x-k*u,y,2,8*u)));ok(g.pan-q>=120&&g.wheel==z&&g.mods==0,w+" pan "+(g.pan-q));fing(v,x,y,2,8*u,false);v.runQ();adv(5000);
 }
 static String S(Link l){String[] o={""};l.setListener(new Link.Listener(){public void onStatus(Link.Status s,String t){o[0]=s+" "+t;}public void onRumble(int s){}});l.setListener(null);return o[0];}
 static android.view.InputDevice dev(float... am){var d=new android.view.InputDevice();for(int i=0;i<am.length;i+=2)d.mins.put((int)am[i],am[i+1]);return d;}
 static float[] ax(float... kv){float[] a=new float[48];for(int i=0;i<kv.length;i+=2)a[(int)kv[i]]=kv[i+1];return a;}
 static boolean[] hs(int... k){boolean[] a=new boolean[48];for(int i:k)a[i]=true;return a;}
 static PadState rd(ControllerMap m,float[] a,boolean[] h,float[] lo,Integer... k){PadState p=new PadState();m.read(new HashSet<>(List.of(k)),a,h,lo,p);return p;}
 static int[] info(int... kv){int[] i=new int[Native.INFO];i[0]=1;i[1]=2;for(int k=0;k<kv.length;k+=4){int b=2+kv[k]*4;i[b]=1;i[b+1]=kv[k+1];i[b+2]=kv[k+2];i[b+3]=kv[k+3];}return i;}
 static void phone() throws Exception { PadState p=new PadState();
  // Xbox-style: triggers on Z/RZ. Generic: right stick on Z/RZ, triggers on gas/brake.
  int[] xb=info(0,-32768,32767,0,1,-32768,32767,0,2,0,255,0,3,-32768,32767,0,4,-32768,32767,0,5,0,255,0,16,-1,1,0,17,-1,1,0);
  var r=new RawPad(xb,""); r.read(p); ok(p.sameController(new PadState()),"raw rest "+p.lt+" "+p.rx);
  r.events(new int[]{1,0x130,1,3,2,255,3,3,32767,3,1,-32768,3,16,-1,0,0,0}); r.read(p); ok(p.buttons==(PadState.SOUTH|PadState.L2|PadState.LEFT)&&p.lt==255&&p.rt==0&&p.rx>32700&&p.ly>32700,"raw xbox "+p.buttons+" "+p.lt+" "+p.rt);
  int[] ge=info(0,0,255,128,1,0,255,128,2,0,255,128,5,0,255,128,9,0,255,0,10,0,255,0); r=new RawPad(ge,""); r.read(p); ok(p.sameController(new PadState()),"raw generic rest");
  r.events(new int[]{3,2,255,3,10,255,1,0x137,1}); r.read(p); ok(p.rx>32000&&p.lt==255&&p.rt==0&&(p.buttons&PadState.R1)!=0,"raw generic");
  // a setup learned through Android's renamed axes still fits the raw ones
  r=new RawPad(xb,"0=k97;6=a17:0:1;7=a18:0:1;13=a11:0:1;14=a14:0:1"); r.read(p); ok(p.lt==0&&p.rt==0,"learned rest "+p.lt); r.events(new int[]{1,0x131,1,3,5,255,3,3,32767,3,4,32767}); r.read(p); ok((p.buttons&1)!=0&&p.rt==255&&p.lt==0&&p.rx>32700&&p.ry<-32700,"learned raw "+p.rt+" "+p.rx);
  // app <-> helper messages
  int[] got=new int[8]; android.os.Binder fake=new android.os.Binder(){ protected boolean onTransact(int c,android.os.Parcel d,android.os.Parcel o,int f){ if(c==PhoneHelper.START){ android.os.IBinder app=d.readStrongBinder(); o.writeInt(0); try{ var q=android.os.Parcel.obtain();q.writeInt(5);q.writeString("Pad");q.writeIntArray(xb);app.transact(PhoneHelper.ADDED,q,null,1); q=android.os.Parcel.obtain();q.writeInt(5);q.writeIntArray(new int[]{1,0x130,1});app.transact(PhoneHelper.EVENTS,q,null,1);}catch(Exception e){throw new RuntimeException(e);} } else for(int i=0;i<7;i++)got[i]=d.readInt(); return true; } };
  String[] seen={""}; var l=new PhoneLink(new android.content.Context(){public android.content.pm.PackageManager getPackageManager(){return new android.content.pm.PackageManager(){public android.content.pm.PackageInfo getPackageInfo(String a,int b){return new android.content.pm.PackageInfo();}};}},new PhoneLink.Controllers(){public void added(int i,String n,int[] f){seen[0]+=n+f.length;}public void events(int i,int[] e){seen[0]+=" e"+e[1];}public void removed(int i){}},false);
  l.start(); rikka.shizuku.Shizuku.c.onServiceConnected(null,fake); ok(S(l).startsWith("CONNECTED")&&seen[0].equals("Pad258 e304"),"helper talk "+seen[0]); p.clear();p.buttons=3;p.ry=-9;l.update(p);ok(got[0]==3&&got[6]==-9,"state sent"); l.stop();
  // see-through controls
  boolean[] hid={false}; var v=new PadView(null,0,1,false,false,false,false,x->{}); v.setOverlay(()->hid[0]=true); v.onSizeChanged(2400,1080,0,0); var im=new BufferedImage(2400,1080,1);var g=im.createGraphics();g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING,java.awt.RenderingHints.VALUE_ANTIALIAS_ON);g.setPaint(new java.awt.GradientPaint(0,0,new java.awt.Color(0x9fd8ff),0,1080,new java.awt.Color(0xf4fff0)));g.fillRect(0,0,2400,1080);v.onDraw(new android.graphics.Canvas(g));javax.imageio.ImageIO.write(im,"png",new java.io.File(System.getProperty("shots")+"/overlay.png"));
  float u=1080/100f; v.onTouchEvent(ev(0,0,1200,9*u)); ok(hid[0],"hide button"); }
 static void bridge() throws Exception { android.bluetooth.BluetoothServerSocket.port=47821; android.os.Handler.q.clear();
  var ad=new android.bluetooth.BluetoothAdapter();var hid=new android.bluetooth.BluetoothHidDevice();var pc=new android.bluetooth.BluetoothDevice(); int[] rum={0};
  var l=new BluetoothLink(new android.content.Context(),ad,null,true,false); Link.replace(l); ad.l.onServiceConnected(19,hid); hid.cb.onAppStatusChanged(null,true); hid.cb.onConnectionStateChanged(pc,2); Thread.sleep(500);
  ok(S(l).equals("CONNECTED Xbox on PC"),"bridge status "+S(l)); l.setListener(new Link.Listener(){public void onStatus(Link.Status s,String t){}public void onRumble(int s){rum[0]=s;}});
  int n=hid.sent.size(); PadState p=new PadState();p.buttons=PadState.NORTH;p.rt=99;p.lx=1234;p.addKey(5);l.update(p);Thread.sleep(150); boolean quiet=true,key=false; for(var b:hid.sent.subList(n,hid.sent.size())){ if(b.length==9&&b[0]!=0)quiet=false; if(b.length==8&&b[2]==5)key=true; } ok(quiet&&key,"plain gamepad rests, keyboard stays"); 
  Thread.sleep(200); p.clear(); l.update(p); Thread.sleep(150); Link.replace(null); android.bluetooth.BluetoothServerSocket.port=0; Thread.sleep(200); }
 static String[] st={""}; static int[] rm={0};
 static WifiLink go(SavedPc pc,byte[] id,SavedPc[] kept) throws Exception { WifiLink l=new WifiLink(pc,id,true,x->kept[0]=x); st[0]=""; l.setListener(new Link.Listener(){public void onStatus(Link.Status s,String t){st[0]=s+" "+t;}public void onRumble(int s){rm[0]=s;}}); l.start(); Thread.sleep(500); return l; }
 static void wifi(String right) throws Exception { byte[] id=Secure.random(8); String why=""; try{Pairing.run("127.0.0.1","111111",id,"Java phone");}catch(Pairing.Problem e){why=e.getMessage();} ok(why.startsWith("Wrong PIN"),"wrong pin "+why);
  SavedPc pc=Pairing.run("127.0.0.1",right,id,"Java phone"); ok(!pc.guest&&pc.addresses.get(0).equals("127.0.0.1")&&!pc.name.isEmpty(),"paired "+pc.format());
  pc=SavedPc.parse(pc.format()+"\nbroken|line\n").get(0); SavedPc[] kept={null}; WifiLink l=go(pc,id,kept); ok(st[0].startsWith("CONNECTED Wi-Fi"),"wifi "+st[0]); ok(rm[0]==180,"rumble");
  PadState p=new PadState(); p.buttons=PadState.SOUTH|PadState.UP;p.lx=-32767;p.ry=1234;p.lt=200;p.mx=40;p.my=-25;p.wheel=120;p.pan=-240;p.mouse=1;p.mods=2;p.addKey(4);p.addKey(0x52); l.update(p); Thread.sleep(100); p.clear();p.mouse=0; l.update(p); Thread.sleep(100); l.stop(); Thread.sleep(100);
  l=go(new SavedPc(pc.id,pc.secret,false,"Old name",List.of("192.0.2.77","127.0.0.1")),id,kept); ok(st[0].startsWith("CONNECTED"),"no PIN, one dead address "+st[0]); ok(kept[0]!=null&&kept[0].addresses.get(0).equals("127.0.0.1")&&!kept[0].name.equals("Old name"),"learns the address"); l.stop(); Thread.sleep(100);
  l=go(pc,Secure.random(8),kept); ok(st[0].startsWith("ERROR The PC forgot"),"forgotten "+st[0]); l.stop(); Thread.sleep(100);
  byte[] g=Secure.random(8); SavedPc gp=Pairing.run("127.0.0.1","222222",g,"Guest phone"); l=go(gp,g,kept); ok(gp.guest&&st[0].endsWith("guest"),"guest "+st[0]); p=new PadState();p.addKey(0x0B);p.buttons=1;l.update(p);Thread.sleep(100);l.stop();Thread.sleep(100); }
 static void away(){ for(String h:new String[]{"100.64.0.1","100.127.9.9","pc.tail1234.ts.net"}) ok(WifiLink.overTailscale(h),h); for(String h:new String[]{"100.63.0.1","100.128.0.1","192.168.1.2","100.x.1.1","my-pc"}) ok(!WifiLink.overTailscale(h),h); }
 static void gyro(){ var g=new Gyro(Gyro.STICK,1); g.gravity(0,9.8f,0); g.rotate(0,0,0.01f,.01f); ok(g.x==0&&g.y==0,"still"); g.rotate(0,-1,0,.01f); ok(g.x>.3f&&g.y==0,"turn right "+g.x); g.rotate(1,0,0,.01f); ok(g.y>.3f&&g.x==0,"tip up"); g.rotate(0,-20,0,.01f); ok(g.x==1,"full");
  var f=new Gyro(Gyro.STICK,1); f.gravity(0,0,9.8f); f.rotate(0,0,-1,.01f); ok(f.x>.3f,"turn right lying flat"); var m=new Gyro(Gyro.MOUSE,1); m.gravity(0,9.8f,0); m.rotate(0,-1,0,.01f); ok(Math.abs(m.x-9.5f)<.01f,"mouse "+m.x);
  float[] a=Motion.toScreen(1,0,0,0),b=Motion.toScreen(1,9.8f,0,0),c=Motion.toScreen(3,-9.8f,0,0); ok(b[1]>9&&c[1]>9,"up in both landscapes");
  PadState[] o={new PadState()}; var v=new PadView(null,0,0,false,false,true,true,x->o[0].set(x)); v.onSizeChanged(2400,1080,0,0); v.setAim(.5f,-.5f); ok(o[0].rx==16384&&o[0].ry<-16000,"aim stick"); PadState e=new PadState();e.rx=32767;v.setController(e);ok(Math.hypot(o[0].rx,o[0].ry)<32769,"stays round");
  v.setController(new PadState());v.setAimOnly(true);v.setAim(.4f,0);ok(o[0].rx==0,"waits for trigger");v.moveMouse(50,0);ok(o[0].mx==0,"mouse waits");e.clear();e.lt=255;v.setController(e);ok(o[0].rx>13000,"aims with trigger");v.moveMouse(5.5f,0);v.moveMouse(5.5f,0);ok(o[0].mx==11,"mouse adds up "+o[0].mx); }
 static void pads(){ float[] z=new float[48]; var std=hs(0,1,11,14,15,16,17,18); var m=new ControllerMap();
  int[] code={96,97,99,100,102,103,106,107,108,109,110}, want={1,2,4,8,PadState.L1,PadState.R1,PadState.L3,PadState.R3,PadState.START,PadState.SELECT,PadState.HOME};
  for(int i=0;i<code.length;i++) ok(rd(m,ax(),std,z,code[i]).buttons==want[i],"key "+code[i]);
  var p=rd(m,ax(0,1,1,-1,11,-.5f,14,.5f,17,1,18,.5f,15,-1),std,z); ok(p.lx==32767&&p.ly==32767&&p.rx<-16000&&p.ry<-16000&&p.lt==255&&p.rt==128&&(p.buttons&PadState.LEFT)!=0,"standard axes");
  p=rd(m,ax(17,.1f),std,z,104); ok(p.lt==26&&p.buttons==0,"analog beats key "+p.lt); ok(rd(m,ax(),hs(0,1,11,14),z,105).rt==255,"digital trigger");
  float[] lo=new float[48];lo[11]=lo[14]=-1; p=rd(m,ax(11,-1,14,1,12,.8f),hs(0,1,11,12,13,14),lo); ok(p.lt==0&&p.rt==255&&p.rx>26000,"old style triggers");
  // learn an oddly wired controller, then play it back
  var l=new Learner(); l.motion(ax(5,-1,6,-1)); int[] odd={190,189,191,188,192,193}; for(int c:odd){l.key(c,true);l.key(c,false);} ok(l.step==6,"learn keys "+l.step);
  l.key(odd[0],true);l.key(odd[0],false);ok(l.step==6,"no double use");
  for(int t=5;t<=6;t++){ l.key(189+t,true); l.motion(ax(5,t==5?.2f:-1,6,t==6?.2f:-1)); l.motion(ax(5,t==5?1:-1,6,t==6?1:-1)); l.key(189+t,false); ok(l.step==t+1,"waits"); l.motion(ax(5,-1,6,-1)); ok(l.step==t+2,"trigger learned "+l.step); }
  for(int c:new int[]{196,197}){l.key(c,true);l.key(c,false);} l.skip(); for(int c:new int[]{198,199}){l.key(c,true);l.key(c,false);}
  l.motion(ax(5,-1,6,-1,20,1));l.motion(ax(5,-1,6,-1)); l.motion(ax(5,-1,6,-1,19,-1));l.motion(ax(5,-1,6,-1)); ok(l.done(),"done "+l.step);
  var q=ControllerMap.parse(l.map.format()); ok(q.format().equals(l.map.format())&&q.custom,"saved "+q.format());
  p=rd(q,ax(5,1,6,-1,20,.9f,19,-.9f),hs(),z,190); ok(p.buttons==(PadState.SOUTH|PadState.L2)&&p.lt==255&&p.rt==0&&p.rx>29000&&p.ry<-29000,"played back "+p.buttons+" "+p.lt+" "+p.ry);
  ok(!ControllerMap.parse("junk;;=").custom&&!ControllerMap.parse("99=k1").custom&&!ControllerMap.parse("1=a99:0:1").custom,"damaged setup ignored");
  // together with touch
  PadState[] g={new PadState()};var v=new PadView(null,0,0,false,false,true,true,x->g[0].set(x));v.onSizeChanged(2400,1080,0,0);var L=new PadLayout(0,0,2400,1080,true);
  PadState o=new PadState();o.buttons=PadState.NORTH;o.lx=9000;o.rt=77;v.setController(o);ok(g[0].buttons==8&&g[0].lx==9000&&g[0].rt==77,"outside in");
  var a=L.items.stream().filter(i->i.mask==PadState.SOUTH&&i.kind==1).findFirst().get();d(v,a);ok(g[0].buttons==9,"touch and pad");u(v,a);v.setController(new PadState());ok(g[0].sameController(new PadState()),"let go"); }
 static void bt(){ var H=android.os.Handler.class; android.os.Handler.q.clear();
  var ad=new android.bluetooth.BluetoothAdapter();var hid=new android.bluetooth.BluetoothHidDevice();var pc=new android.bluetooth.BluetoothDevice(); var ctx=new android.content.Context();
  var l=new BluetoothLink(ctx,ad,null,true,false); Link.replace(l); ok(android.content.Context.svc==1,"service"); hid.refuse=2; ad.l.onServiceConnected(19,hid); l.resume(); 
  for(int i=0;i<4&&hid.regs==0;i++)android.os.Handler.run(); ok(hid.regs==1,"one registration "+hid.regs); android.os.Handler.run(); ok(hid.regs==1,"still one "+hid.regs);
  hid.cb.onAppStatusChanged(pc,true); ok(S(l).startsWith("WAITING Ready")&&hid.connects==0,"ready "+S(l));
  var in=new android.content.Intent("");in.dev=pc;in.st=12;android.content.Context.rx.onReceive(ctx,in); android.os.Handler.run(); ok(hid.connects==1,"connects after pairing "+hid.connects);
  hid.cb.onConnectionStateChanged(pc,0); android.os.Handler.run(); ok(hid.connects==2,"retries"); hid.cb.onConnectionStateChanged(pc,2); ok(S(l).startsWith("CONNECTED")&&hid.sent.size()>=1,"connected");
  int n=hid.sent.size();PadState p=new PadState();p.buttons=1;l.update(p);ok(hid.sent.size()==n+1&&hid.sent.get(n)[0]==1,"press sent");
  hid.cb.onAppStatusChanged(null,false);android.os.Handler.run();ok(hid.regs==2,"re-registers");hid.cb.onAppStatusChanged(null,true);ok(hid.connects==3,"reconnects");
  for(int i=0;i<5;i++){hid.cb.onConnectionStateChanged(pc,0);android.os.Handler.run();} ok(S(l).startsWith("ERROR Couldn't"),"gives up "+S(l));
  Link.replace(null);android.os.Handler.run();ok(android.content.Context.svc==0&&android.content.Context.rx==null,"stopped"); System.out.println(Link.history()); }
 static void adv(long d){android.os.SystemClock.t+=d;}
 static void mouse(PadLayout L,PadView v,PadState g,int st,String w){ var p=L.items.stream().filter(z->z.kind==PadLayout.TOUCHPAD).findFirst().get(); float x=p.x,y=p.y,u=L.unit; adv(5000);
  v.onTouchEvent(ev(0,0,x,y));adv(80);v.onTouchEvent(ev(1,0,x,y));ok(g.mouse==1&&g.buttons==0,w+" tap");v.runQ();ok(g.mouse==0,w+" tap end");adv(5000);
  int m0=g.mx,m1=g.my;v.onTouchEvent(ev(0,0,x,y));for(int k=1;k<=6;k++)v.onTouchEvent(ev(2,0,x+k*u,y-k*u));v.onTouchEvent(ev(1,0,x+6*u,y-6*u));ok(g.mx-m0>50&&g.my-m1< -50&&g.mouse==0,w+" move "+(g.mx-m0));v.runQ();adv(5000);
  v.onTouchEvent(ev(0,0,x,y));v.onTouchEvent(ev(5,1,x,y,x+5*u,y));adv(90);v.onTouchEvent(ev(6,1,x,y,x+5*u,y));v.onTouchEvent(ev(1,0,x,y));ok(g.mouse==2,w+" right");v.runQ();ok(g.mouse==0,w+" right end");adv(5000);
  int w0=g.wheel;m0=g.mx;m1=g.my;v.onTouchEvent(ev(0,0,x,y));v.onTouchEvent(ev(5,1,x,y,x+5*u,y));for(int k=1;k<=8;k++)v.onTouchEvent(ev(2,0,x,y+k*u,x+5*u,y+k*u));v.onTouchEvent(ev(6,1,x,y+8*u,x+5*u,y+8*u));v.onTouchEvent(ev(2,0,x,y+4*u));v.onTouchEvent(ev(1,0,x,y));ok(g.wheel-w0>=120&&g.my==m1&&g.mx==m0&&g.mouse==0,w+" scroll "+(g.wheel-w0));v.runQ();adv(5000);
  v.onTouchEvent(ev(0,0,x,y));adv(60);v.onTouchEvent(ev(1,0,x,y));v.runQ();adv(100);v.onTouchEvent(ev(0,0,x,y));v.runQ();ok(g.mouse==1,w+" drag");for(int k=1;k<5;k++)v.onTouchEvent(ev(2,0,x+k*u,y));ok(g.mouse==1,w+" drag2");v.onTouchEvent(ev(1,0,x,y));ok(g.mouse==0,w+" drag end");adv(5000);
  v.onTouchEvent(ev(0,0,x,y));adv(600);v.runQ();ok(g.buttons==(st==1?PadState.EXTRA:0),w+" hold");v.onTouchEvent(ev(1,0,x,y));ok(g.buttons==0&&g.mouse==0,w+" hold end");adv(5000);
  PadState sent=new PadState(),now=new PadState();now.mx=300;now.my=-5;now.wheel=250;now.mouse=1;int n=0,sx=0,wh=0;byte[] r;while((r=HidReport.mouse(now,sent))!=null){n++;sx+=r[1];wh+=r[3];}ok(n==3&&sx==300&&wh==2,"bt mouse "+n);
 }
 public static void main(String[] a) throws Exception {
  int[][] sizes={{1280,720},{1920,1080},{2160,1080},{2400,1080},{2520,1080},{1280,800},{2048,1536},{960,540}};
  String[] n={"xbox","ps","switch","keyboard","touch","menu"};
  for(boolean mo:new boolean[]{false,true}) for(int gm=0;gm<PadLayout.GAMES;gm++) for(int st=0;st<6;st++) for(int[] s:sizes){ PadLayout L=new PadLayout(st,gm,s[0],s[1],mo); String w=n[st]+gm+(mo?"m":"")+" "+s[0]+"x"+s[1];
   for(int i=0;i<L.items.size();i++){ var p=L.items.get(i);
     ok(p.x-p.hw>=0&&p.x+p.hw<=s[0]&&p.y-p.hh>=0&&p.y+p.hh<=s[1],w+" offscreen "+p.kind+p.label);
     for(int j=i+1;j<L.items.size();j++){ var q=L.items.get(j); boolean hit; if(p.area()||q.area()) continue;
      if(p.round&&q.round) hit=Math.hypot(p.x-q.x,p.y-q.y)<p.hw+q.hw+L.unit;
      else { hit=Math.abs(p.x-q.x)<p.hw+q.hw+L.unit&&Math.abs(p.y-q.y)<p.hh+q.hh+L.unit; }
      if(p.kind!=9||q.kind!=9||Math.abs(p.x-q.x)<p.hw+q.hw&&Math.abs(p.y-q.y)<p.hh+q.hh) ok(!hit,w+" overlap "+p.kind+p.label+" / "+q.kind+q.label);} }
   if(st>=3||gm==PadLayout.NO_LOOK||gm==PadLayout.RHYTHM) continue; // these have their own checks
   // every button reachable by touch
   PadState[] got={new PadState()}; PadView v=new PadView(null,st,gm,false,false,mo,true,x->got[0].set(x)); v.onSizeChanged(s[0],s[1],0,0);
   if(mo) mouse(L,v,got[0],st,w); if(mo) keys(L,v,got[0],s,n[st],w); for(var p:L.items){ if(p.kind==PadLayout.TOUCHPAD||p.kind==PadLayout.TOGGLE||p.area()) continue; v.onTouchEvent(ev(0,0,p.x,p.y)); if(p.mask!=0) ok(got[0].buttons==p.mask,w+" press "+p.label+" "+got[0].buttons);
     v.onTouchEvent(ev(1,0,p.x,p.y)); ok(got[0].sameController(new PadState()),w+" release "+p.label);
     if(p.kind==PadLayout.DPAD){int[] m={PadState.RIGHT,PadState.UP,PadState.LEFT,PadState.DOWN};int[][] d={{1,0},{0,-1},{-1,0},{0,1}};
       for(int k=0;k<4;k++){v.onTouchEvent(ev(0,0,p.x+d[k][0]*p.hw*.7f,p.y+d[k][1]*p.hw*.7f));ok(got[0].buttons==m[k],"dpad "+k);v.onTouchEvent(ev(1,0,0,0));}
       v.onTouchEvent(ev(0,0,p.x+p.hw*.5f,p.y-p.hw*.5f));ok(got[0].buttons==(PadState.UP|PadState.RIGHT),"diag");v.onTouchEvent(ev(1,0,0,0));}
     if(p.kind==PadLayout.PEDAL_R){v.onTouchEvent(ev(0,0,p.x,p.y-p.hh*.6f));ok(got[0].rt==255,"gas full");v.onTouchEvent(ev(2,0,p.x,p.y+p.hh*.5f));ok(got[0].rt>50&&got[0].rt<140,"gas part "+got[0].rt);v.onTouchEvent(ev(1,0,0,0));}
     if(p.kind==PadLayout.FACE&&p.mask==PadState.R2){v.onTouchEvent(ev(0,0,p.x,p.y));ok(got[0].rt==255,"face R2");v.onTouchEvent(ev(1,0,0,0));}
     if(p.kind==PadLayout.STICK_L){v.onTouchEvent(ev(0,0,p.x,p.y));v.onTouchEvent(ev(2,0,p.x,p.y-p.hw*3));ok(got[0].ly>=32766&&got[0].lx==0,"stick up "+got[0].ly);
       var f=L.items.stream().filter(z->z.mask==PadState.SOUTH).findFirst().get(); v.onTouchEvent(ev(5,1,p.x,p.y-p.hw*3,f.x,f.y)); ok(got[0].buttons==1&&got[0].ly>=32766,"stick + A");
       v.onTouchEvent(ev(3,0,0,0));ok(got[0].sameController(new PadState()),"cancel");}
   }
   if(mo&&(s[0]==2400||s[0]==1280&&s[1]==720)){ BufferedImage im=new BufferedImage(s[0],s[1],1); var g=im.createGraphics(); g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING,java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
     v.setStatus(s[0]==2400?Link.Status.CONNECTED:Link.Status.ERROR,s[0]==2400?"Wi-Fi  4 ms":"This phone can't act as a Bluetooth gamepad. Use Wi-Fi.");
     if(s[0]==2400){var f=L.items.stream().filter(z->z.mask==PadState.SOUTH).findFirst().get();var k=L.items.stream().filter(z->z.kind==2||z.kind==4).findFirst().get();
       v.onTouchEvent(ev(0,0,k.x+k.hw*.6f,k.y-k.hw*.6f));v.onTouchEvent(ev(5,1,k.x+k.hw*.6f,k.y-k.hw*.6f,f.x,f.y));}
     v.onDraw(new android.graphics.Canvas(g)); javax.imageio.ImageIO.write(im,"png",new java.io.File(System.getProperty("shots")+"/"+n[st]+"_"+gm+"_"+s[0]+".png")); }
  }
  Edits.run(sizes); Keys.run(); Mobile.run(sizes); NoLook.run(sizes); Taps.run(); Rhythm.run(sizes); Guide.run(); bt(); pads(); phone(); gyro(); away();
  ok(Tilt.steer(0,9.8f,0)==0,"level");ok(Tilt.steer(-9.8f*.7071f,9.8f*.7071f,0)==1,"tilt right");float ha=Tilt.steer(9.8f*.342f,9.8f*.94f,0);ok(ha<-.4&&ha>-.55,"tilt left "+ha);
  {PadState[] g={new PadState()};PadView v=new PadView(null,0,2,false,false,true,true,x->g[0].set(x));v.onSizeChanged(2400,1080,0,0);v.setTilt(.5f);ok(g[0].lx==16384,"tilt lx");PadLayout L=new PadLayout(0,2,2400,1080,true);var k=L.items.stream().filter(z->z.kind==2).findFirst().get();v.onTouchEvent(ev(0,0,k.x-k.hw,k.y));ok(g[0].lx<-32000,"stick beats tilt");v.onTouchEvent(ev(1,0,0,0));v.releaseAll();v.setTilt(0);ok(g[0].lx==0,"tilt off");
   var gs=L.items.stream().filter(z->z.kind==12).findFirst().get();v.setTilt(.4f);v.onTouchEvent(ev(0,0,gs.x,gs.y+gs.hh*.2f));v.setStatus(Link.Status.CONNECTED,"Wi-Fi  4 ms");shot(v,new int[]{2400,1080},"race");}
  ok(HidReport.pack(new PadState()).length==9,"hid len"); StringBuilder sb=new StringBuilder(); for(byte b:HidReport.descriptor(true))sb.append(String.format("%02x",b)); System.out.println("DESC "+sb);
  // real wifi link to real python server
  if(a.length>0){ System.out.println("found "+WifiLink.find("127.0.0.1").size());
   wifi(a[0]); }
  if(a.length>0) bridge();
  System.out.println("fails="+fails); System.exit(fails==0?0:1);
 } }
