// ===== 남은 만남 서비스워커 (v1) =====
// 이 파일은 remain-meet.html 에만 적용돼요 (다른 앱과 충돌 방지)
// 수정할 때마다 아래 CACHE 숫자를 올려 주세요
const CACHE='remain-meet-shell-v1';
const ASSETS=['./remain-meet.html','./remain-meet-icon-192.png','./remain-meet-icon-512.png','./remain-meet.webmanifest'];
self.addEventListener('install',e=>{e.waitUntil(caches.open(CACHE).then(c=>c.addAll(ASSETS)));self.skipWaiting()});
self.addEventListener('activate',e=>{e.waitUntil(caches.keys().then(keys=>Promise.all(keys.filter(k=>k.startsWith('remain-meet-shell-')&&k!==CACHE).map(k=>caches.delete(k)))).then(()=>self.clients.claim()))});
self.addEventListener('fetch',e=>{
  const u=new URL(e.request.url);
  if(e.request.method!=='GET'||u.origin!==self.location.origin)return;
  // 화면: 인터넷 먼저, 안 되면 저장본
  if(e.request.mode==='navigate'){
    e.respondWith(fetch(e.request).then(r=>{if(r.ok){const copy=r.clone();caches.open(CACHE).then(c=>c.put('./remain-meet.html',copy))}return r}).catch(()=>caches.match('./remain-meet.html')));
    return;
  }
  if(ASSETS.some(a=>new URL(a,self.location.href).pathname===u.pathname))e.respondWith(caches.match(e.request).then(c=>c||fetch(e.request)));
});
