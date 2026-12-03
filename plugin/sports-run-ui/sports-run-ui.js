// Optional sports-run page extension. Lucide icons: ISC, see THIRD_PARTY_NOTICES.md.
(function(theme){
  if(location.origin!=='https://tyxylp.xjtu.edu.cn'||
    !location.pathname.startsWith('/bdlp_h5_fitness_test/view/h5xajt/'))return false;
  var pageBg=theme.dark?'#0F1115':theme.background;
  var card=theme.dark?'#1A1D23':'#FFFFFF';
  var tint=theme.dark?'#1B2130':'#EDF1FF';
  var line=theme.dark?'#2A2F38':'#E4E6EA';
  var sub=theme.dark?'#9AA2AE':'#6B7280';
  var controlBg=theme.dark?'#303640':'#EDF1F5';
  var controlFg=theme.dark?'#ECEEF2':'#353B46';
  var brand=theme.primary;
  (function(){
          try { if (window.DarkReader) DarkReader.disable(); } catch (e) {}
          (function(){
  var key='dzhz.sports.run.rules-acknowledged.v1';
  var tipsKey='dzhz.sports.run.tips-dismissed.v1';
  var root=document.documentElement;
  var acknowledged=root.hasAttribute('data-dzhz-run-rules-acknowledged');
  try{acknowledged=acknowledged||localStorage.getItem(key)==='1';}catch(e){}
  if(acknowledged)root.setAttribute('data-dzhz-run-rules-acknowledged','1');
  try{
    if(localStorage.getItem(tipsKey)==='1')root.setAttribute('data-dzhz-run-tips-dismissed','1');
  }catch(e){}
  if(!document.getElementById('dzhz-run-rules-style')){
    var style=document.createElement('style');
    style.id='dzhz-run-rules-style';
    style.textContent='html[data-dzhz-run-rules-acknowledged] .runing-modal-pass,'+
      'html[data-dzhz-run-tips-dismissed] .runing-handle__tips{display:none!important}';
    document.head.appendChild(style);
  }
  if(!window.__dzhzRunRulesClick){
    window.__dzhzRunRulesClick=true;
    document.addEventListener('click',function(event){
      var target=event.target;
      var close=target&&target.closest&&target.closest('.runing-handle__tips-icon');
      if(close){
        root.setAttribute('data-dzhz-run-tips-dismissed','1');
        try{localStorage.setItem(tipsKey,'1');}catch(e){}
      }
      var button=target&&target.closest&&target.closest('.runing-modal-pass .modal_green');
      if(!button||button.textContent.trim()!=='我知道了')return;
      root.setAttribute('data-dzhz-run-rules-acknowledged','1');
      try{localStorage.setItem(key,'1');}catch(e){}
    },true);
  }
  // Clear only this modal's Vue flag so its drawer cannot leave an invisible input mask.
  function dismissAcknowledgedRules(){
    if(!document.querySelector('.runing'))return;
    try{
      var pages=getCurrentPages();
      var page=pages[pages.length-1];
      var vm=page&&page.$vm;
      if(vm&&root.hasAttribute('data-dzhz-run-rules-acknowledged')&&vm.showPassSetting===true)vm.showPassSetting=false;
      if(vm&&root.hasAttribute('data-dzhz-run-tips-dismissed')&&vm.showTips===true)vm.showTips=false;
    }catch(e){}
  }
  dismissAcknowledgedRules();
  if(!window.__dzhzRunRulesObserver){
    window.__dzhzRunRulesObserver=new MutationObserver(dismissAcknowledgedRules);
    window.__dzhzRunRulesObserver.observe(document.body,{
      childList:true,subtree:true,attributes:true,attributeFilter:['style']
    });
  }
})();
          (function(){
  // Lucide locate-fixed / refresh-cw, ISC; see THIRD_PARTY_NOTICES.md.
  var icons={
    locate:'<line x1="2" x2="5" y1="12" y2="12"/><line x1="19" x2="22" y1="12" y2="12"/><line x1="12" x2="12" y1="2" y2="5"/><line x1="12" x2="12" y1="19" y2="22"/><circle cx="12" cy="12" r="7"/><circle cx="12" cy="12" r="3"/>',
    refresh:'<path d="M3 12a9 9 0 0 1 9-9 9.75 9.75 0 0 1 6.74 2.74L21 8"/><path d="M21 3v5h-5"/><path d="M21 12a9 9 0 0 1-9 9 9.75 9.75 0 0 1-6.74-2.74L3 16"/><path d="M8 16H3v5"/>'
  };
  function ensureButton(row,kind,label){
    var button=row.querySelector('.dzhz-run-'+kind);
    if(!button){
      button=document.createElement('button');
      button.type='button';
      button.className='dzhz-run-control dzhz-run-'+kind;
      button.title=label;
      button.setAttribute('aria-label',label);
      row.appendChild(button);
    }
    if(!button.querySelector('svg')){
      button.innerHTML='<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">'+icons[kind]+'</svg>';
    }
    button.classList.add('dzhz-run-control');
  }
  function pageVm(){
    try{var pages=getCurrentPages();return pages[pages.length-1].$vm;}catch(e){return null;}
  }
  function isRunHome(){
    var route=location.hash.replace(/^#/,'');
    return route==='/pages/run/index'||route.indexOf('/pages/run/index?')===0;
  }
  // Enter the run page only after the school's login bridge and page config are ready.
  // The state guard lives for this document so theme reinjection cannot navigate twice.
  function openRunningPage(){
    if(!isRunHome()||window.__dzhzRunLandingStarted)return;
    try{
      var app=document.querySelector('uni-app');
      var mapInfo=app&&app.__vue__&&app.__vue__.$store&&app.__vue__.$store.state.map.mapInfo;
      if(!mapInfo||!mapInfo.config||typeof mapInfo.config!=='object')return;
      if(!document.querySelector('.run__start-btn'))return;
      if(!window.uni||typeof window.uni.reLaunch!=='function')return;
      window.__dzhzRunLandingStarted=true;
      window.uni.reLaunch({
        url:'/pages_run/runing',
        fail:function(){window.__dzhzRunLandingStarted=false;}
      });
    }catch(e){window.__dzhzRunLandingStarted=false;}
  }
  function locate(){
    var vm=pageVm();
    if(!vm||!vm.mapCtx)return;
    var point=vm.point||{};
    var latitude=Number(point.latitude==null?vm.latitude:point.latitude);
    var longitude=Number(point.longitude==null?vm.longitude:point.longitude);
    if(!Number.isFinite(latitude)||!Number.isFinite(longitude)||(latitude===0&&longitude===0)){
      if(window.uni)uni.showToast({title:'正在获取当前位置，请稍后重试',icon:'none'});
      return;
    }
    var element=document.querySelector('.runing-map uni-map');
    var map=element&&element.__vue__&&element.__vue__._map;
    if(map&&typeof map.setZoomAndCenter==='function'){
      map.setZoomAndCenter(17,[longitude,latitude]);
    }else{
      if(map&&typeof map.setZoom==='function')map.setZoom(17);
      vm.mapCtx.moveToLocation({latitude:latitude,longitude:longitude});
    }
  }
  // Outside the school's scoring window the page hides checkpoints and starts free runs;
  // say so on the panel so an empty card does not look like a failure.
  function windowHint(){
    try{
    var el=document.getElementById('dzhz-window-hint');
    var host=document.querySelector('.runing-handle');
    if(!host){if(el)el.remove();return;}
    var vm=pageVm();
    var mapInfo=null;
    try{
      var app=document.querySelector('uni-app');
      mapInfo=app&&app.__vue__&&app.__vue__.$store&&app.__vue__.$store.state.map.mapInfo;
    }catch(e){}
    var cfg=(mapInfo&&mapInfo.config)||{};
    var windows=(cfg.time_rule_arr||[]).map(function(t){
      return [Number(t.start_time),Number(t.end_time)];
    }).filter(function(w){return isFinite(w[0])&&isFinite(w[1])&&w[1]>w[0];});
    if(!windows.length){if(el)el.remove();return;}
    if(vm&&(vm.isStart||Number(vm.runTime)>0)){if(el)el.remove();return;}
    var now=new Date();
    var second=now.getHours()*3600+now.getMinutes()*60+now.getSeconds();
    var inside=windows.some(function(w){return second>=w[0]&&second<w[1];});
    if(inside){if(el)el.remove();return;}
    if(!el){
      el=document.createElement('div');
      el.id='dzhz-window-hint';
      var anchor=host.querySelector('.runing-handle__info');
      if(anchor)host.insertBefore(el,anchor);else host.appendChild(el);
    }
    var dark=document.documentElement.getAttribute('data-dzg-dark')==='1';
    el.style.cssText='margin:0 3px 10px;padding:9px 12px;border-radius:14px;'+
      'font-size:12px;line-height:1.5;display:flex;gap:8px;align-items:flex-start;'+
      (dark?'background:rgba(251,191,36,.16);color:#F5C451;':'background:rgba(245,158,11,.12);color:#A16207;');
    var pad=function(n){return (n<10?'0':'')+n;};
    var clock=function(v){return pad(Math.floor(v/3600))+':'+pad(Math.floor(v%3600/60));};
    var ranges=windows.map(function(w){return clock(Number(w[0]))+'–'+clock(Number(w[1]));}).join('、');
    var hint='⏱ 当前不在计分时段（'+ranges+'），开跑将记为自由跑，不计成绩。';
    if(el.textContent!==hint)el.textContent=hint;
    }catch(e){}
  }
  function tune(){
    try{ openRunningPage(); }catch(e){}
    try{ windowHint(); }catch(e){}
    var row=document.querySelector('.runing-handle__btns');
    if(row){
      var original=row.querySelector('.runing-handle__btns-icon');
      if(original){
        ensureButton(row,'locate','回到当前位置');
        // Free runs have no school refresh control.
        var vm=pageVm();
        if(vm&&vm.isStart===false&&Number(vm.runTime||0)===0&&row.querySelectorAll('.runing-handle__btns-icon').length>1)ensureButton(row,'refresh','刷新打卡点');
        else row.querySelector('.dzhz-run-refresh')?.remove();
        if(!row.hasAttribute('data-dzhz-locate'))row.setAttribute('data-dzhz-locate','1');
      }else{
        row.querySelectorAll('.dzhz-run-control').forEach(function(button){button.remove();});
        row.removeAttribute('data-dzhz-locate');
      }
    }
    document.querySelectorAll('.runing-handle__nav').forEach(function(nav){
      if(nav.querySelector('[src*="icon-run-dingwei"],[src*="icon-run-hegebiaozhun"]')&&!nav.hasAttribute('data-dzhz-redundant-nav')){
        nav.setAttribute('data-dzhz-redundant-nav','1');
      }
    });
    var element=document.querySelector('.runing-map uni-map');
    var component=element&&element.__vue__;
    var map=component&&component._map;
    if(map&&map!==window.__dzhzGestureMap){
      if(typeof map.setStatus==='function'){
        map.setStatus({dragEnable:true,zoomEnable:true,doubleClickZoom:false,touchZoom:true,rotateEnable:false,pitchEnable:false});
      }else if(typeof map.setOptions==='function'){
        map.setOptions({draggable:true,disableDoubleClickZoom:true,gestureHandling:'greedy'});
      }
      window.__dzhzGestureMap=map;
    }
  }
  if(window.__dzhzRunControlsHandler)document.removeEventListener('click',window.__dzhzRunControlsHandler,true);
  window.__dzhzRunControlsHandler=function(event){
      var target=event.target;
      var custom=target&&target.closest&&target.closest('.dzhz-run-control');
      var original=target&&target.closest&&target.closest('.runing-handle__btns-icon');
      if(!custom&&!original)return;
      var row=(custom||original).closest('.runing-handle__btns');
      if(!row)return;
      event.preventDefault();
      event.stopImmediatePropagation();
      if(custom?custom.classList.contains('dzhz-run-locate'):original===row.querySelector('.runing-handle__btns-icon'))locate();
      else {
        var vm=pageVm();
        if(vm&&vm.isStart===false&&Number(vm.runTime||0)===0)location.reload();
      }
  };
  document.addEventListener('click',window.__dzhzRunControlsHandler,true);
  tune();
  if(window.__dzhzRunControlsObserver)window.__dzhzRunControlsObserver.disconnect();
  window.__dzhzRunControlsObserver=new MutationObserver(tune);
  window.__dzhzRunControlsObserver.observe(document.body,{childList:true,subtree:true});
  // The SDK can create its map object after the map element is already mounted.
  if(window.__dzhzRunControlsTimer)clearInterval(window.__dzhzRunControlsTimer);
  window.__dzhzRunControlsTimer=setInterval(tune,800);
})();
          var style=document.getElementById('dzhz-run-theme');
          if(!style){style=document.createElement('style');style.id='dzhz-run-theme';document.head.appendChild(style);}
          document.documentElement.setAttribute('data-dzg-dark',''+(theme.dark?'1':'0')+'');
          style.textContent='uni-page-head{display:none!important}'+
            'html{height:100vh!important}'+
            'body,uni-app,uni-page,uni-page-wrapper,uni-page-body{height:100%!important;min-height:100%!important}'+
            'html,body,uni-page-body{background:'+pageBg+'!important;color:'+theme.foreground+'!important}'+
            'uni-page-body>div,.uni-page-wrapper,.pages-run-index,.runing{background:'+pageBg+'!important}'+
            'uni-page-wrapper{--window-top:0px!important}'+
            'uni-button{border-radius:20px!important}'+
            'uni-button[type=primary],.run__start-btn,.runing-handle__btn--primary{background:'+brand+'!important;background-image:none!important}'+
            '.run__notice{background:'+tint+'!important;border-radius:20px!important}'+
            '.run__notice-txt{color:'+brand+'!important}'+
            '.run__label,.runing-state__label,.runing-handle__item-pass{color:'+sub+'!important}'+
            '.run__nav,.run__count-item,.runing-handle__nav{background:'+card+'!important}'+
            '.run__nav,.run__handle,.runing-state,.u-model,.runing-handle__tips{border-radius:20px!important}'+
            '.run__handle{background:'+card+'!important;border:1px solid '+line+'!important}'+
            '.run__handle uni-view,.runing-handle__item-label{color:'+theme.foreground+'!important}'+
            '.runing{--dzhz-run-inset:10px}'+
            '.runing-state{background:'+card+'!important;top:var(--dzhz-run-inset)!important;left:var(--dzhz-run-inset)!important;right:var(--dzhz-run-inset)!important;margin:0!important}'+
            '.runing-state__num{color:'+theme.foreground+'!important}'+
            '.runing-handle{background:transparent!important;border:0!important;box-shadow:none!important;border-radius:0!important;overflow:visible!important;left:var(--dzhz-run-inset)!important;right:var(--dzhz-run-inset)!important;bottom:var(--dzhz-run-inset)!important}'+
            '.runing-handle .runing-handle__info{background:'+card+'!important;border:1px solid '+line+'!important;box-shadow:none!important;border-radius:20px!important;margin-top:0!important}'+
            '.runing-handle__scroll,.runing-handle__btns{background:transparent!important}'+
            '.runing-handle__btns>.runing-handle__btns-icon{display:none!important}'+
            '.runing-handle__btns[data-dzhz-locate]{min-height:44px!important}'+
            '.runing-handle__btns[data-dzhz-locate]>.runing-handle__btn{max-width:calc(100% - 112px)!important}'+
            '.dzhz-run-control{position:absolute!important;box-sizing:border-box;width:44px;height:44px;padding:10px;border:0;border-radius:50%;background:'+controlBg+'!important;color:'+controlFg+'!important;display:flex;align-items:center;justify-content:center;cursor:pointer;-webkit-tap-highlight-color:transparent}'+
            '.dzhz-run-control:active{opacity:.7}'+
            '.dzhz-run-locate{left:0!important}.dzhz-run-refresh{right:0!important}'+
            '.dzhz-run-control svg{display:block;width:24px;height:24px;flex:none;pointer-events:none}'+
            '.runing-handle__nav[data-dzhz-redundant-nav],.runing-handle__nav:has([src*="icon-run-dingwei"]),.runing-handle__nav:has([src*="icon-run-hegebiaozhun"]){display:none!important}'+
            '.runing-map,.runing-map uni-map,.runing-map canvas{touch-action:none!important;overscroll-behavior:contain}'+
            '.runing-handle__item{background:transparent!important}'+
            '.runing-handle__tips{background:'+tint+'!important;border:0!important;box-shadow:none!important;margin-bottom:10px!important}'+
            '.runing-handle__tips-tag,.runing-handle__tips uni-view[class*=tag]{border:0!important;background:'+tint+'!important;color:'+brand+'!important}'+
            '.runing-handle__tips-txt{color:'+brand+'!important}'+
            '.runing-handle__nav{border:1px solid '+line+'!important}'+
            '.u-model{background:'+card+'!important;color:'+theme.foreground+'!important;overflow:hidden!important;box-shadow:0 18px 48px rgba(0,0,0,.28)!important}'+
            '.u-model__content,.u-model__content uni-view{color:'+theme.foreground+'!important}'+
            '.modal-btns .u-button{background:transparent!important;color:'+brand+'!important}'+
            // uni 原生确认框（如“本次跑步距离过短”）与 App 弹窗统一
            '.uni-modal{background:'+card+'!important;border-radius:20px!important;overflow:hidden!important;box-shadow:0 24px 60px rgba(0,0,0,.32)!important}'+
            '.uni-modal__title,.uni-modal__bd,.uni-modal__bd *{color:'+theme.foreground+'!important}'+
            '.uni-modal__ft{border-top:1px solid '+line+'!important;background:transparent!important}'+
            '.uni-modal__btn{color:'+brand+'!important;background:transparent!important}'+
            '.uni-modal__btn_primary,.uni-modal__btn--primary{color:'+brand+'!important;font-weight:600!important}'+
            '.uni-modal__btn:after{border-color:'+line+'!important}'+
            // 开跑倒计时整屏遮罩跟主题一致
            '.runing-mask{background:'+pageBg+'!important}'+
            '.runing-mask__txt,.runing-mask__txt *{color:'+brand+'!important}'+
            // 学校弹窗（u-drawer + u-model）与 App 弹窗统一
            '.u-mode-center-box{background:'+card+'!important;border-radius:20px!important;overflow:hidden!important;color:'+theme.foreground+'!important}'+
            '.modal-btn{border-radius:20px!important;font-weight:600!important}'+
            '.u-model__title,.u-model__content,.u-model__content uni-view{color:'+theme.foreground+'!important}'+
            '.modal-btn--primary{background:'+brand+'!important;color:#FFFFFF!important}'+
            '.modal_green{background:'+brand+'!important;color:#FFFFFF!important;border:0!important}'+
            '.modal-btn--default{background:transparent!important;color:'+theme.foreground+'!important;border:1px solid '+line+'!important}'+
            (theme.dark?'uni-map{filter:invert(1) hue-rotate(180deg) saturate(.5) brightness(.8) contrast(.95)!important}':'')+
            '';
        })();
  return true;
})
