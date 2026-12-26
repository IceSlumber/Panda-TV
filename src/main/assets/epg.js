// Only this packaged script is executed. The provider returns data, never code.

function key(name) {
  var n = name.toUpperCase().replace(/[\s_－-]/g,"").replace(/＋/g,"+").replace(/超高清|高清|超清|HD$/g,"");
  if (/^CCTV4K/.test(n))return "CCTV4K";
  if (n !== "CCTV4K") n = n.replace(/4K$/,"");
  if (/欧洲|美洲|EUO|AME|国际版/.test(n)) return n;
  var m = /^(CCTV|CETV)(\d+)(\+?)/.exec(n);
  if (m && n !== "CCTV4K") return m[1]+Number(m[2])+m[3];
  return ({"国学频道":"国学","CETV早期教育":"早期教育","卡酷少儿":"卡酷动画","北京卡酷":"卡酷动画","北京纪实科教":"纪实科教","上海东方卫视":"东方卫视"})[n] || n;
}
function match(namesJson,listingsJson,idsJson,tvgJson){
 var names=JSON.parse(namesJson),labels=JSON.parse(listingsJson),ids=JSON.parse(idsJson),tvg=JSON.parse(tvgJson);
 var wanted=Object.create(null),byId=Object.create(null);
 names.forEach(function(n,i){
  var k=key(n);(wanted[k]||(wanted[k]=[])).push(i);
  if(tvg[i])(byId[tvg[i]]||(byId[tvg[i]]=[])).push(i);
 });
 return JSON.stringify(labels.map(function(label,i){
  var k=key(label),list=(wanted[k]||[]).slice(),direct=byId[ids[i]]||[];
  direct.forEach(function(j){if(list.indexOf(j)<0&&!/^\d+$/.test(ids[i]))list.push(j)});
  return list.map(function(j){
   var exact=/4K/i.test(names[j])===/4K/i.test(label);
   return [j,(exact?40:10)+(names[j]===label?4:0)+(direct.indexOf(j)>=0?6:0)];
  });
 }));
}
