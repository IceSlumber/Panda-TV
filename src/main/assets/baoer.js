// Read the public link in the provider's browser session. Only one chunk
// is outstanding at a time, including on low-memory 32-bit devices.
var baoerState = "wait", baoerReader, baoerTotal = 0;
function startBaoer(history) {
  var links = document.querySelectorAll("a[href]");
  for (var i = 0; i < links.length; i++) {
    var a = links[i];
    if (a.origin !== location.origin || !/\.xml(\.gz)?$/i.test(a.pathname)) continue;
    if (!(history ? /回看|7\s*天|七天/ : /今日|当天/).test(a.textContent)) continue;
    fetch(a.href, {credentials:"same-origin", redirect:"error", cache:"no-store"})
      .then(function(r) {
        if (!r.ok || Number(r.headers.get("Content-Length")) > 32000000) throw Error();
        baoerReader = r.body.getReader();
        nextBaoer();
      }).catch(function(){ baoerState = "error"; });
    return "wait";
  }
  return "error";
}
function nextBaoer() {
  baoerState = "wait";
  baoerReader.read().then(function(part) {
    if (part.done) { baoerState = "end"; return; }
    var b = part.value, s = "";
    if ((baoerTotal += b.length) > 32000000) throw Error();
    for (var i=0; i<b.length; i+=8192)
      s += String.fromCharCode.apply(null, b.subarray(i,i+8192));
    baoerState = ":" + btoa(s);
  }).catch(function(){ baoerState = "error"; });
}
function readBaoer() {
  var result = baoerState;
  if (result.charAt(0) === ":") nextBaoer();
  return result;
}
