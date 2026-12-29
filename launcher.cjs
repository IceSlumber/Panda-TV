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
 function oval(x,y,rx,ry,color,angle=0){
  c.beginPath();c.ellipse(x,y,rx,ry,angle,0,Math.PI*2);c.fillStyle=color;c.fill();
 }
 if(!adaptive){
  c.beginPath();
  if(kind==='round')c.arc(50,50,50,0,Math.PI*2);
  else c.roundRect(0,0,W,100,banner||kind==='tv'?0:22);
  c.clip();
  c.fillStyle=banner?grad(0,0,W,90,'#087e79','#063e47','#061d30'):grad(10,0,82,100,'#69f4c9','#14c6aa','#008e89');
  c.fillRect(0,0,W,100);
  if(banner){
   for(const radius of [43,51,59,67]){
    c.beginPath();c.arc(43,50,radius,0,Math.PI*2);
    c.strokeStyle='#66ffe21c';c.lineWidth=.6;c.stroke();
   }
   c.fillStyle='#fff';c.font='900 23px "Microsoft YaHei"';c.fillText('熊猫',84,57);
   c.fillStyle='#62ffce';c.font='900 25px Arial';c.fillText('TV',132,57);
   c.font='bold 6px Arial';c.letterSpacing='2.8px';c.fillText('PANDA TV',86,70);
  }
 }
 c.translate(banner?43:50,50);
 const k=banner?.79:adaptive?.66:kind==='round'?.94:1;
 c.scale(k,k);c.translate(-50,-50);
 const dark='#102331',light=mono?'#fff':grad(45,28,55,87,'#ffffff','#feffff','#d7f3ee');
 for(const x of [22,78])oval(x,29,15,15,mono?'white':dark);
 if(mono)c.globalCompositeOperation='destination-out';
 else for(const x of [22,78])oval(x,30,8,8,'#334956');
 if(mono)for(const x of [22,78])oval(x,30,8,8,'#000');
 c.globalCompositeOperation='source-over';
 const face='M 50 18 C 72 18 90 35 90 58 C 90 77 72 86 50 86 C 28 86 10 77 10 58 C 10 35 28 18 50 18 Z';
 if(!mono){c.save();c.translate(0,2);fill(face,'#06364040');c.restore()}
 fill(face,light);
 if(mono)c.globalCompositeOperation='destination-out';
 for(const side of [-1,1]){
  oval(50+side*18,52,11.5,15,dark,-side*.6);
  if(!mono)oval(50+side*23,66,5,2.5,'#ffb59e');
 }
 fill('M44 62 Q44 59 50 59 Q56 59 56 62 Q56 64 50 67 Q44 64 44 62',dark);
 c.strokeStyle=dark;c.lineWidth=2.5;c.lineCap='round';c.stroke(new Path2D('M50 66 V69 M42 69 Q46 75 50 69 Q54 75 58 69'));
 c.globalCompositeOperation='source-over';
 oval(34,50,4.1,4.1,'#fff');
 fill('M64 45 Q63 44 62 46 L62 54 Q62 56 64 55 L71 51 Q73 50 71 49 Z',mono?'white':'#65ffce');
 if(!mono){
  c.save();c.translate(50,22);
  fill('M-2 1 Q2 -14 19 -14 Q17 0 -2 1','#006550');
  fill('M-2 1 Q2 -11 19 -14 Q9 -9 -2 1','#afff78');
  fill('M0 1 Q-13 1 -14 -10 Q-2 -9 0 1','#008966');
  c.restore();
 }
 const result=document.createElement('canvas');result.width=w;result.height=h;const out=result.getContext('2d');out.imageSmoothingQuality='high';out.drawImage(canvas,0,0,w,h);
 return result.toDataURL().split(',')[1];
 };
 });
 for(const [i,d] of ['mdpi','hdpi','xhdpi','xxhdpi','xxxhdpi'].entries()){
  const f=[1,1.5,2,3,4][i];
  for(const [name,dp] of Object.entries({banner:320,icon:48,round:48})){
   const data=await p.evaluate(([w,kind])=>icon(w,kind),[dp*f,name==='banner'?name:'tv']);
   put('mipmap-television-'+d,name+'.png',Buffer.from(data,'base64'));
  }
  for(const [name,dp] of Object.entries({banner:160,icon:80,round:80,fg:108,mono:108})){
   const data=await p.evaluate(([w,kind])=>icon(w,kind),[dp*f,name]);
   put('mipmap-'+d,name+'.png',Buffer.from(data,'base64'));
  }
 }
 for(const v of [26,33])for(const name of ['icon','round']){
  put('mipmap-anydpi-v'+v,name+'.xml','<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android"><background android:drawable="@drawable/lanbo_bg"/><foreground android:drawable="@mipmap/fg"/>'+(v>=33?'<monochrome android:drawable="@mipmap/mono"/>':'')+'</adaptive-icon>');
 }
 put('drawable','lanbo_bg.xml','<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="rectangle"><gradient android:startColor="#69f4c9" android:centerColor="#14c6aa" android:endColor="#008e89" android:angle="315"/></shape>');
 await p.evaluate(()=>{for(const [w,k] of [[640,'banner'],[160,'icon'],[112,'round']]){let im=new Image();im.src='data:image/png;base64,'+icon(w,k);document.body.append(im)}});
 await p.waitForTimeout(150);await p.screenshot({path:'docs/images/panda.png'});
 await b.close();
})().catch(e=>{console.error(e);process.exit(1)})
