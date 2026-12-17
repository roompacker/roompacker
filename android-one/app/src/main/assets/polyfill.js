/* 룸메이드 원 앱 전용: 크롬에는 있지만 앱 화면에는 없는 기능을 채워요 */
(function(){
  if(window.__rmPoly||!window.RMNative)return;
  window.__rmPoly=true;
  var N=window.RMNative;

  // 1) 공유 (카톡 보고서 보내기 등)
  try{
    Object.defineProperty(navigator,'share',{configurable:true,value:function(d){
      d=d||{};
      var t=[d.title,d.text,d.url].filter(function(x){return x;}).join('\n');
      N.share(t);
      return Promise.resolve();
    }});
    Object.defineProperty(navigator,'canShare',{configurable:true,value:function(){return true;}});
  }catch(e){}

  // 2) 복사
  try{
    var wt=function(t){N.copy(String(t==null?'':t));return Promise.resolve();};
    if(navigator.clipboard){navigator.clipboard.writeText=wt;}
    else{Object.defineProperty(navigator,'clipboard',{configurable:true,value:{writeText:wt}});}
  }catch(e){}

  // 3) 파일 저장 (백업 내보내기 → 폰의 '다운로드' 폴더)
  try{
    var blobs={};
    var oc=URL.createObjectURL.bind(URL), orv=URL.revokeObjectURL.bind(URL);
    URL.createObjectURL=function(o){var u=oc(o);try{if(o instanceof Blob)blobs[u]=o;}catch(e){}return u;};
    URL.revokeObjectURL=function(u){setTimeout(function(){delete blobs[u];try{orv(u);}catch(e){}},60000);};
    var save=function(name,blob){
      var r=new FileReader();
      r.onload=function(){N.saveFile(name,blob.type||'application/octet-stream',String(r.result).split(',')[1]||'');};
      r.readAsDataURL(blob);
    };
    var ac=HTMLAnchorElement.prototype.click;
    HTMLAnchorElement.prototype.click=function(){
      var h=this.href||'';
      if(this.hasAttribute('download')){
        var name=this.getAttribute('download')||'roommade-file';
        if(blobs[h]){save(name,blobs[h]);return;}
        if(/^data:/.test(h)){fetch(h).then(function(r){return r.blob();}).then(function(b){save(name,b);});return;}
      }
      return ac.apply(this,arguments);
    };
  }catch(e){}
})();
