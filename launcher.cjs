const fs=require('fs'),{chromium}=require(process.env.PW_PATH||'playwright');
(async()=>{
 const b=await chromium.launch({executablePath:process.env.CHROME||'C:/Program Files/Google/Chrome/Application/chrome.exe',headless:true});
 const p=await b.newPage({viewport:{width:1050,height:500}});
 const res='src/main/res/';
 const put=(dir,name,data)=>{fs.mkdirSync(res+dir,{recursive:true});fs.writeFileSync(res+dir+'/'+name,data)};
 await p.setContent('<style>body{margin:0;background:#071322;display:flex;align-items:center;justify-content:center;gap:32px;height:100vh}</style>');
 await p.evaluate(()=>{
 window.icon=(w,kind)=>{
 const banner=kind==='banner',adaptive=kind==='fg'||kind==='mono',mono=kind==='mono',h=banner?w*9/16:w;
 const canvas=document.createElement('canvas');canvas.width=w*3;canvas.height=h*3;
 const c=canvas.getContext('2d'),S=h*3/100;c.scale(S,S);
 const W=w/h*100;
 function grad(x,y,a,b,...colors){const g=c.createLinearGradient(x,y,a,b);colors.forEach((clr,i)=>g.addColorStop(i/(colors.length-1),clr));return g}
 function fill(path,color){c.fillStyle=color;c.fill(new Path2D(path))}
 if(!adaptive){
  c.beginPath();
  if(kind==='round')c.arc(50,50,50,0,Math.PI*2);
  else c.roundRect(0,0,W,100,banner?0:22);
  c.clip();
  c.fillStyle=grad(0,0,W,100,'#104095','#071e57','#071431');c.fillRect(0,0,W,100);
  if(banner){
   for(let i=0;i<19;i++){
    c.beginPath();c.moveTo(-3,67+i*2.8);c.bezierCurveTo(73,127+i*.5,105,25+i*4,184,52+i*3.2);
    c.lineWidth=.38;c.strokeStyle='rgba(33,196,255,'+(.05+i*.013)+')';c.stroke()
   }
   c.fillStyle='#ffffff';c.font='bold 21px Microsoft YaHei';c.fillText('蓝波直播',70,53);
   c.fillStyle='#73e9ff';c.font='bold 6.5px Arial';c.letterSpacing='1.8px';c.fillText('LANBO  TV',72,66);
   c.fillStyle='#27eed7';c.fillRect(126,63,27,1.2);
  }
 }
 c.translate(banner?39:50,50);
 const k=banner?.67:adaptive?.69:kind==='round'?.90:1;
 c.scale(k,k);c.translate(-50,-50);
 fill('M 21 61 L 21 25 Q 21 10 34 17 L 79 42 Q 89 48 80 55 L 68 62 Q 58 32 40 47 L 21 62 Z',mono?'white':grad(20,10,50,55,'#f7ffff','#81f5ff'));
 fill('M 12 60 C 29 80 38 31 57 51 Q 50 48 45 59 C 36 81 20 81 12 60 Z',mono?'white':grad(12,67,53,51,'#238dff','#24fff2'));
 fill('M 23 81 C 48 88 46 50 58 56 Q 63 59 64 65 L 35 82 Q 28 86 23 81 Z',mono?'white':grad(23,83,64,60,'#246eff','#18e1f8'));
 const result=document.createElement('canvas');result.width=w;result.height=h;const out=result.getContext('2d');out.imageSmoothingQuality='high';out.drawImage(canvas,0,0,w,h);
 return result.toDataURL().split(',')[1];
 };
 });
 for(const [i,d] of ['mdpi','hdpi','xhdpi','xxhdpi','xxxhdpi'].entries()){
  const f=[1,1.5,2,3,4][i];
  for(const [name,dp] of Object.entries({banner:160,icon:80,round:80,fg:108,mono:108})){
   const data=await p.evaluate(([w,kind])=>icon(w,kind),[dp*f,name]);
   put('mipmap-'+d,name+'.png',Buffer.from(data,'base64'));
  }
 }
 for(const v of [26,33])for(const name of ['icon','round']){
  put('mipmap-anydpi-v'+v,name+'.xml','<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android"><background android:drawable="@drawable/lanbo_bg"/><foreground android:drawable="@mipmap/fg"/>'+(v>=33?'<monochrome android:drawable="@mipmap/mono"/>':'')+'</adaptive-icon>');
 }
 put('drawable','lanbo_bg.xml','<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="rectangle"><gradient android:startColor="#104095" android:centerColor="#071e57" android:endColor="#071431" android:angle="315"/></shape>');
 await p.evaluate(()=>{for(const [w,k] of [[640,'banner'],[160,'icon'],[112,'round']]){let im=new Image();im.src='data:image/png;base64,'+icon(w,k);document.body.append(im)}});
 await p.waitForTimeout(150);await p.screenshot({path:'../outputs/Lanbo-2.5.0-icons.png'});
 await b.close();
})().catch(e=>{console.error(e);process.exit(1)})
