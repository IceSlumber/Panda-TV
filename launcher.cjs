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
 const ink='#10132c';
 const stroke=(path,color,width)=>{
  c.strokeStyle=color;c.lineWidth=width;c.lineJoin=c.lineCap='round';c.stroke(new Path2D(path));
 };
 const circle=(x,y,r,color)=>{c.beginPath();c.arc(x,y,r,0,Math.PI*2);c.fillStyle=color;c.fill()};
 if(!adaptive){
  c.beginPath();
  if(kind==='round')c.arc(50,50,50,0,Math.PI*2);
  else c.roundRect(0,0,W,100,banner||kind==='tv'?0:23);
  c.clip();
  c.fillStyle=banner?grad(0,0,W,100,'#233ed7','#172178','#111441'):grad(0,0,90,110,'#59baff','#476bff','#5326d9');
  c.fillRect(0,0,W,100);
  if(banner){
   for(let r=41;r<=113;r+=12){
    c.beginPath();c.arc(44,50,r,0,Math.PI*2);c.lineWidth=.7;c.strokeStyle='#95d9ff20';c.stroke();
   }
   c.fillStyle='#fff';c.font='900 22px "Microsoft YaHei"';c.fillText('熊猫',85,56);
   c.fillStyle='#fff180';c.font='900 23px Arial';c.fillText('TV',131,56);
   c.fillStyle='#c6dfff';c.font='bold 6px Arial';c.letterSpacing='2.5px';c.fillText('PANDA TV',87,69);
  }
 }
 c.translate(banner?42:50,50);
 const k=banner?.73:adaptive?.64:kind==='round'?.91:1;
 c.scale(k,k);c.translate(-50,-50);
 const antenna='M38 11 L50 25 L64 9';
 stroke(antenna,mono?'white':ink,5);
 for(const [x,y] of [[38,11],[64,9]])circle(x,y,3.6,mono?'white':'#fff180');
 for(const x of [21,79]){
  circle(x,30,14.5,mono?'white':ink);
  if(!mono)circle(x,30,8.7,'#364364');
 }
 const screen='M50 23 C80 23 89 25 92 47 C96 77 88 87 50 87 C12 87 4 77 8 47 C11 25 20 23 50 23Z';
 if(!mono){
  c.save();c.translate(0,3);fill(screen,'#11103866');stroke(screen,'#11103866',6);c.restore();
 }
 fill(screen,mono?'white':grad(45,31,50,88,'#fff','#fff','#b9dbff'));
 if(!mono)stroke(screen,ink,5);
 if(mono)c.globalCompositeOperation='destination-out';
 for(const x of [31,69]){
  c.save();c.translate(x,52);c.rotate(x===31?.47:-.47);
  c.beginPath();c.ellipse(0,0,11,14,0,0,Math.PI*2);c.fillStyle=ink;c.fill();c.restore();
  if(!mono){
   c.beginPath();c.ellipse(x===31?23:77,67,5,2.6,0,0,Math.PI*2);c.fillStyle='#ff8d91';c.fill();
  }
 }
 fill('M44 60 Q44 57.5 50 57.5 Q56 57.5 56 60 Q56 62 50 65 Q44 62 44 60Z',ink);
 stroke('M50 63 V66 M42 66 Q46 71 50 66 Q54 71 58 66',ink,2.6);
 fill('M44 68 Q50 84 56 68Z',ink);
 c.globalCompositeOperation='source-over';
 if(!mono)fill('M47 71 Q50 76 53 71 Q50 69 47 71Z','#ff8189');
 for(const x of [33,67]){
  circle(x-1.3,49,3.6,'white');
  if(!mono)circle(x+2.8,54.5,1.4,'#a9d9ff');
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
 put('drawable','lanbo_bg.xml','<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="rectangle"><gradient android:startColor="#59baff" android:centerColor="#476bff" android:endColor="#5326d9" android:angle="315"/></shape>');
 await p.evaluate(()=>{for(const [w,k] of [[640,'banner'],[160,'icon'],[112,'round']]){let im=new Image();im.src='data:image/png;base64,'+icon(w,k);document.body.append(im)}});
 await p.waitForTimeout(150);await p.screenshot({path:'docs/images/panda.png'});
 await b.close();
})().catch(e=>{console.error(e);process.exit(1)})
