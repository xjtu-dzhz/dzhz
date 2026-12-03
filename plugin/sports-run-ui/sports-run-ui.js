// Optional sports-run extension. Lucide icons: ISC, see NOTICE.md.
(function(theme){
  if(location.origin!=='https://tyxylp.xjtu.edu.cn'||
    !location.pathname.startsWith('/bdlp_h5_fitness_test/view/h5xajt/'))return false;
  if(window.__dzhzRunUi){
    window.__dzhzRunUi.updateTheme(theme);
    return true;
  }

  var root=document.documentElement;
  var memoryKey='dzhz.sports.run.reminders.v2';
  var memory={};
  try{memory=JSON.parse(localStorage.getItem(memoryKey)||'{}')||{};}catch(e){}
  if(typeof memory!=='object'||Array.isArray(memory))memory={};
  var state={
    frame:0,bootstrap:0,clock:0,locateTimer:0,attempt:0,landingAttempts:0,generation:0,
    vm:null,unwatch:null,observed:undefined,observedState:undefined,observedHandle:undefined,
    observedButtons:undefined,modal:null,active:false,destroyed:false,
    map:null,failedMap:null,pending:null,locateRequest:0,themeKey:'',dark:false,
    mapStyleMap:null,mapStyleOriginal:'',
    configKey:'',rulesText:'',tipsText:'',prompted:{},darkReaderWasEnabled:false
  };
  var retries=[100,250,500,1000,2000,4000,8000];
  var icons={
    standards:'<rect width="8" height="4" x="8" y="2" rx="1" ry="1"/><path d="M16 4h2a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2h2"/><path d="M12 11h4M12 16h4M8 11h.01M8 16h.01"/>',
    close:'<path d="M18 6 6 18"/><path d="m6 6 12 12"/>',
    locate:'<line x1="2" x2="5" y1="12" y2="12"/><line x1="19" x2="22" y1="12" y2="12"/><line x1="12" x2="12" y1="2" y2="5"/><line x1="12" x2="12" y1="19" y2="22"/><circle cx="12" cy="12" r="7"/><circle cx="12" cy="12" r="3"/>',
    refresh:'<path d="M3 12a9 9 0 0 1 9-9 9.75 9.75 0 0 1 6.74 2.74L21 8"/><path d="M21 3v5h-5"/><path d="M21 12a9 9 0 0 1-9 9 9.75 9.75 0 0 1-6.74-2.74L3 16"/><path d="M8 16H3v5"/>'
  };
  function route(){return location.hash.replace(/^#/,'').split('?')[0];}
  function supportedRoute(){return route()==='/pages/run/index'||route()==='/pages_run/runing';}
  function pageVm(){
    try{var pages=getCurrentPages();return pages[pages.length-1].$vm;}catch(e){return null;}
  }
  function config(){
    try{
      var value=document.querySelector('uni-app').__vue__.$store.state.map.mapInfo.config;
      return value&&typeof value==='object'&&!Array.isArray(value)?value:null;
    }catch(e){return null;}
  }
  function unfinished(vm){return !!vm&&(vm.isStart!==false||Number(vm.runTime||0)!==0);}
  function notify(message){
    try{if(window.uni&&typeof uni.showToast==='function')uni.showToast({title:message,icon:'none'});}catch(e){}
  }
  function persist(){
    try{localStorage.setItem(memoryKey,JSON.stringify(memory));}catch(e){}
  }
  function text(element){return element?element.textContent.replace(/\s+/g,' ').trim():'';}
  // Whitelist rule fields: never persist the launch URL, tokens or the whole school store.
  function ruleConfig(){
    var cfg=config();
    if(!cfg||typeof cfg!=='object')return '';
    var result={};
    ['term_id','game_id','run_zone_id','log_mode','repeat_num','point_num','pace_str',
      'run_start_time','run_end_time','week_time','rule_status','run_tip_type',
      'run_notes','run_tips','is_limit_range','log_logic','pass_num','pass_rate',
      'is_capture_zone','capture_type','is_register_face'].forEach(function(key){
      var value=cfg[key];
      if(value===null||['string','number','boolean'].indexOf(typeof value)>=0)result[key]=value;
      else if(key==='week_time'&&Array.isArray(value))result[key]=value.map(String);
    });
    ['time_rule_arr','running_time'].forEach(function(key){
      if(!Array.isArray(cfg[key]))return;
      result[key]=cfg[key].map(function(item){
        var row={};
        ['start_time','end_time','min_log_num','min_distance','max_distance',
          'min_pace','max_pace','pace_str','point_num_online','point_num_offline'].forEach(function(field){
          var value=item&&item[field];
          if(['string','number','boolean'].indexOf(typeof value)>=0)row[field]=value;
        });
        return row;
      });
    });
    return Object.keys(result).length?JSON.stringify(result):'';
  }
  function reminder(kind,value){
    var key=ruleConfig();
    if(state.configKey!==key){
      state.configKey=key;state.rulesText='';state.tipsText='';
    }
    var content=text(kind==='rules'?document.querySelector('.runing-modal-pass'):
      value.page.querySelector('.runing-handle__tips'));
    if(content)state[kind+'Text']=content;
    content=state[kind+'Text'];
    if(!key||!content||key.length+content.length>16384)return null;
    return {config:key,content:content};
  }
  function same(a,b){return !!a&&!!b&&a.config===b.config&&a.content===b.content;}
  function syncReminders(value){
    ['rules','tips'].forEach(function(kind){
      var current=reminder(kind,value),saved=memory[kind];
      var field=kind==='rules'?'showPassSetting':'showTips';
      var attr=kind==='rules'?'data-dzhz-run-rules-acknowledged':'data-dzhz-run-tips-dismissed';
      // A hidden modal also needs its school-owned overlay flag cleared.
      var acknowledged=same(current,saved)&&typeof state.vm[field]==='boolean';
      if(acknowledged){
        if(!root.hasAttribute(attr))root.setAttribute(attr,'1');
        if(state.vm[field]===true)state.vm[field]=false;
      }else{
        root.removeAttribute(attr);
        var changed=current||saved&&state.configKey&&saved.config!==state.configKey;
        if(changed&&saved&&!unfinished(state.vm)&&typeof state.vm[field]==='boolean'){
          var signature=current?JSON.stringify(current):state.configKey;
          if(state.prompted[kind]!==signature){
            state.prompted[kind]=signature;
            state.vm[field]=true;
          }
        }
      }
    });
  }
  function resetRulesReminder(){
    delete memory.rules;delete state.prompted.rules;
    try{
      localStorage.setItem(memoryKey,JSON.stringify(memory));
      localStorage.removeItem('dzhz.sports.run.rules-acknowledged.v1');
    }catch(e){}
    root.removeAttribute('data-dzhz-run-rules-acknowledged');
    if(state.vm&&typeof state.vm.showPassSetting==='boolean')state.vm.showPassSetting=true;
    // Opening the rules entry must never uncover the unrelated bottom tip.
    if(state.vm&&typeof state.vm.showTips==='boolean')state.vm.showTips=false;
    schedule();
  }
  function contract(){
    if(route()!=='/pages_run/runing')return null;
    var page=document.querySelector('.runing');
    if(!page||!state.vm||typeof state.vm.isStart!=='boolean')return null;
    var row=page.querySelector('.runing-handle__btns');
    var originals=row?Array.from(row.children).filter(function(el){
      return el.matches('.runing-handle__btns-icon');
    }):[];
    var buttons=row?Array.from(row.children).filter(function(el){
      return el.matches('.runing-handle__btn');
    }):[];
    // The school removes both side icons during running/paused/location-permission states.
    var stage=state.vm.btnState;
    if(stage!=null&&['0','1','2','3'].indexOf(String(stage))<0)return null;
    if(!page.querySelector('.runing-state')||!page.querySelector('.runing-handle__info')||
      !page.querySelector('.runing-map uni-map')||!row||
      buttons.length<1||buttons.length>2||originals.length>2||
      !originals.length&&!unfinished(state.vm)&&String(stage)!=='0')return null;
    return {page:page,row:row,originals:originals,buttons:buttons};
  }
  function mapFor(value){
    var el=value.page.querySelector('.runing-map uni-map');
    return el&&el.__vue__&&el.__vue__._map;
  }
  function mapStyle(map){
    try{return map&&typeof map.getMapStyle==='function'?String(map.getMapStyle()||''):'';}catch(e){return '';}
  }
  function applyMapStyle(map,dark){
    if(!map||typeof map.setMapStyle!=='function')return;
    try{
      if(state.mapStyleMap&&state.mapStyleMap!==map)restoreMapStyle();
      if(state.mapStyleMap!==map){
        state.mapStyleMap=map;
        state.mapStyleOriginal=mapStyle(map)||'amap://styles/normal';
      }
      var wanted=dark?'amap://styles/dark':'amap://styles/normal';
      if(mapStyle(map)!==wanted)map.setMapStyle(wanted);
    }catch(e){}
  }
  function restoreMapStyle(){
    var map=state.mapStyleMap;
    if(map&&typeof map.setMapStyle==='function'&&state.mapStyleOriginal&&mapStyle(map)!==state.mapStyleOriginal){
      try{map.setMapStyle(state.mapStyleOriginal);}catch(e){}
    }
    state.mapStyleMap=null;state.mapStyleOriginal='';
  }
  function canLocate(map){
    return !!map&&(typeof map.setZoomAndCenter==='function'||
      typeof map.setZoom==='function'&&
      (typeof map.setCenter==='function'||state.vm&&state.vm.mapCtx&&typeof state.vm.mapCtx.moveToLocation==='function'));
  }
  function ensureButton(row,kind,label){
    var button=row.querySelector('.dzhz-run-'+kind);
    if(!button){
      button=document.createElement('button');
      button.type='button';button.className='dzhz-run-control dzhz-run-'+kind;
      button.title=label;button.setAttribute('aria-label',label);
      button.innerHTML='<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">'+icons[kind]+'</svg>';
      row.appendChild(button);
    }
    return button;
  }
  function stopLocate(){
    clearTimeout(state.locateTimer);state.locateTimer=0;
    if(state.pending){
      state.pending.button.disabled=false;
      state.pending.button.removeAttribute('aria-busy');
    }
    state.pending=null;
  }
  function failLocate(message,map){
    stopLocate();
    if(map){state.failedMap=map;deactivate();}
    notify(message);
  }
  function tryLocate(value){
    if(!state.pending)return;
    var requestId=state.pending.id;
    var vm=state.vm,map=mapFor(value),point=vm.point||{};
    var lat=point.latitude==null?vm.latitude:point.latitude;
    var lng=point.longitude==null?vm.longitude:point.longitude;
    var latitude=Number(lat),longitude=Number(lng);
    var valid=lat!==null&&lat!==''&&lat!==undefined&&lng!==null&&lng!==''&&lng!==undefined&&
      Number.isFinite(latitude)&&Number.isFinite(longitude)&&Math.abs(latitude)<=90&&Math.abs(longitude)<=180&&
      !(latitude===0&&longitude===0);
    if(valid&&canLocate(map)){
      var generation=state.generation;
      try{
        if(typeof map.setZoomAndCenter==='function')map.setZoomAndCenter(17,[longitude,latitude]);
        else{
          map.setZoom(17);
          if(typeof map.setCenter==='function')map.setCenter([longitude,latitude]);
          else vm.mapCtx.moveToLocation({latitude:latitude,longitude:longitude,
            fail:function(){
              if(!state.destroyed&&state.active&&generation===state.generation&&state.vm===vm&&requestId===state.locateRequest)
                failLocate('定位未完成，请使用学校定位按钮重试',map);
            }});
        }
        stopLocate();
      }catch(e){failLocate('地图暂不可用，请使用学校定位按钮重试',map);}
    }else if(performance.now()>=state.pending.deadline){
      failLocate(valid?'地图尚未就绪，请稍后重试':'暂未获得有效位置，请稍后重试',map&&!canLocate(map)?map:null);
    }else if(!state.locateTimer){
      state.locateTimer=setTimeout(function(){state.locateTimer=0;schedule();},200);
    }
  }
  function startLocate(button,value){
    if(state.pending)return;
    button.disabled=true;button.setAttribute('aria-busy','true');
    state.pending={button:button,deadline:performance.now()+4000,id:++state.locateRequest};
    tryLocate(value);
  }
  function openRunningPage(){
    if(route()!=='/pages/run/index'||window.__dzhzRunLandingStarted||state.landingAttempts>=3)return;
    if(!config()||!document.querySelector('.run__start-btn')||!window.uni||typeof uni.reLaunch!=='function')return;
    window.__dzhzRunLandingStarted=true;state.landingAttempts++;
    try{uni.reLaunch({url:'/pages_run/runing',fail:function(){
      window.__dzhzRunLandingStarted=false;scheduleRetry();
    }});}catch(e){window.__dzhzRunLandingStarted=false;scheduleRetry();}
  }
  function windows(){
    var cfg=config();
    return ((cfg&&Array.isArray(cfg.time_rule_arr))?cfg.time_rule_arr:[]).map(function(t){
      return [Number(t.start_time),Number(t.end_time)];
    }).filter(function(w){return Number.isFinite(w[0])&&Number.isFinite(w[1])&&w[0]>=0&&w[1]<=86400&&w[1]>w[0];});
  }
  function windowHint(value){
    clearTimeout(state.clock);state.clock=0;
    var list=windows(),now=new Date();
    var second=now.getHours()*3600+now.getMinutes()*60+now.getSeconds();
    if(list.length){
      var next=Math.min.apply(Math,[86400].concat(list.flat().filter(function(v){return v>second;})));
      state.clock=setTimeout(schedule,(next-second)*1000-now.getMilliseconds()+50);
    }
    var host=value.page.querySelector('.runing-handle'),el=value.page.querySelector('#dzhz-window-hint');
    if(!host||!list.length||unfinished(state.vm)||list.some(function(w){return second>=w[0]&&second<w[1];})){
      if(el)el.remove();return;
    }
    if(!el){
      el=document.createElement('div');el.id='dzhz-window-hint';
      host.insertBefore(el,host.querySelector('.runing-handle__info'));
    }
    var clock=function(v){return String(Math.floor(v/3600)).padStart(2,'0')+':'+String(Math.floor(v%3600/60)).padStart(2,'0');};
    var ranges=list.map(function(w){return clock(w[0])+'–'+clock(w[1]);}).join('、');
    var message='⏱ 当前不在计分时段（'+ranges+'），开跑将记为自由跑，不计成绩。';
    if(el.textContent!==message)el.textContent=message;
  }
  function activate(value,map){
    ensureButton(value.row,'locate','回到当前位置');
    if(value.originals[0])value.originals[0].setAttribute('data-dzhz-replaced','locate');
    var refresh=value.row.querySelector('.dzhz-run-refresh');
    if(!unfinished(state.vm)&&value.originals.length===2){
      ensureButton(value.row,'refresh','刷新打卡点');
      value.originals[1].setAttribute('data-dzhz-replaced','refresh');
    }else{
      if(refresh)refresh.remove();
    }
    if(value.originals[1])value.originals[1].setAttribute('data-dzhz-replaced','refresh');
    if(!value.row.hasAttribute('data-dzhz-locate'))value.row.setAttribute('data-dzhz-locate','1');
    var count=String(value.buttons.length);
    if(value.row.getAttribute('data-dzhz-actions')!==count)value.row.setAttribute('data-dzhz-actions',count);
    value.page.querySelectorAll('.runing-handle__nav').forEach(function(nav){
      if(nav.querySelector('[src*="icon-run-dingwei"]'))nav.setAttribute('data-dzhz-redundant-nav','1');
      if(nav.querySelector('[src*="icon-run-hegebiaozhun"]')){
        if(!nav.hasAttribute('data-dzhz-icon'))nav.setAttribute('data-dzhz-icon','standards');
        accessible(nav,'合格标准');
      }
    });
    var close=value.page.querySelector('.runing-handle__tips-icon');
    if(close)accessible(close,'关闭打卡提示');
    if(map&&map!==state.map){
      if(typeof map.setStatus==='function')map.setStatus({
        dragEnable:true,zoomEnable:true,doubleClickZoom:false,touchZoom:true,rotateEnable:false,pitchEnable:false
      });
      else if(typeof map.setOptions==='function')map.setOptions({
        draggable:true,disableDoubleClickZoom:true,gestureHandling:'greedy'
      });
      state.map=map;
    }
    applyMapStyle(map,state.dark);
    if(!state.active){
      try{
        state.darkReaderWasEnabled=!!(window.DarkReader&&DarkReader.isEnabled&&DarkReader.isEnabled());
        if(window.DarkReader)DarkReader.disable();
      }catch(e){}
    }
    state.active=true;
    root.setAttribute('data-dzhz-run-ui','running');
    syncReminders(value);windowHint(value);tryLocate(value);
  }
  function deactivate(){
    stopLocate();clearTimeout(state.clock);state.clock=0;
    root.removeAttribute('data-dzhz-run-ui');
    root.removeAttribute('data-dzhz-run-rules-acknowledged');
    root.removeAttribute('data-dzhz-run-tips-dismissed');
    document.querySelectorAll('.dzhz-run-control,#dzhz-window-hint').forEach(function(el){el.remove();});
    ['data-dzhz-replaced','data-dzhz-locate','data-dzhz-actions','data-dzhz-redundant-nav','data-dzhz-icon'].forEach(function(attr){
      document.querySelectorAll('['+attr+']').forEach(function(el){el.removeAttribute(attr);});
    });
    document.querySelectorAll('[data-dzhz-accessible]').forEach(function(el){
      el.getAttribute('data-dzhz-accessible').split(',').forEach(function(attr){if(attr)el.removeAttribute(attr);});
      el.removeAttribute('data-dzhz-accessible');
    });
    if(state.active&&state.darkReaderWasEnabled){
      try{if(window.DarkReader&&DarkReader.enable)DarkReader.enable();}catch(e){}
    }
    restoreMapStyle();
    state.active=false;state.map=null;
  }
  function bindVm(vm){
    if(vm===state.vm)return;
    if(state.unwatch)state.unwatch();
    state.unwatch=null;state.vm=vm;
    if(vm&&typeof vm.$watch==='function'){
      var stops=[];
      state.unwatch=function(){stops.forEach(function(stop){if(typeof stop==='function')stop();});};
      try{
        stops.push(vm.$watch(function(){
          return JSON.stringify([vm.isStart,vm.btnState,Number(vm.runTime||0)>0,vm.showPassSetting,vm.showTips]);
        },schedule));
        stops.push(vm.$watch(ruleConfig,schedule));
      }catch(e){state.unwatch();state.unwatch=null;}
    }
  }
  var observer=new MutationObserver(function(records){
    if(records.some(function(record){
      var el=record.target.nodeType===1?record.target:record.target.parentElement;
      return !el||!el.closest('.runing-map,.dzhz-run-control,#dzhz-window-hint');
    }))schedule();
  });
  function observe(page){
    var modal=page&&document.querySelector('.runing-modal-pass');
    var stateHost=page&&page.querySelector('.runing-state');
    var handle=page&&page.querySelector('.runing-handle');
    var buttons=page&&page.querySelector('.runing-handle__btns');
    if(state.observed===page&&state.modal===modal&&state.observedState===stateHost&&
      state.observedHandle===handle&&state.observedButtons===buttons)return;
    observer.disconnect();
    state.observed=page;state.observedState=stateHost;state.observedHandle=handle;
    state.observedButtons=buttons;state.modal=modal;
    if(!page){observer.observe(document.body,{childList:true,subtree:true});return;}
    var targets=[stateHost,handle,buttons];
    if(modal)targets.push(modal);
    targets=targets.filter(function(target,index){return target&&targets.indexOf(target)===index;});
    if(!targets.length)targets.push(page);
    targets.forEach(function(target){
      observer.observe(target,{childList:true,subtree:true,characterData:true,attributes:true,attributeFilter:['class','style']});
    });
    observer.observe(page,{childList:true});
    var body=page.closest('uni-page-body')||document.querySelector('uni-page-body')||document.body;
    observer.observe(body,{childList:true});
    for(var ancestor=page.parentElement;ancestor;ancestor=ancestor.parentElement){
      observer.observe(ancestor,{childList:true});
    }
  }
  function scheduleRetry(){
    if(state.bootstrap||document.hidden||!supportedRoute()||state.attempt>=retries.length)return;
    if(route()==='/pages/run/index'&&state.landingAttempts>=3)return;
    state.bootstrap=setTimeout(function(){state.bootstrap=0;schedule();},retries[state.attempt++]);
  }
  function refresh(){
    state.frame=0;
    if(state.destroyed||document.hidden)return;
    try{
      if(!supportedRoute()){pause();deactivate();return;}
      bindVm(pageVm());
      if(route()==='/pages/run/index'){
        deactivate();observe(null);openRunningPage();
        if(!window.__dzhzRunLandingStarted)scheduleRetry();
        return;
      }
      var value=contract(),map=value&&mapFor(value);
      if(!value||map&&(map===state.failedMap||!canLocate(map))){
        deactivate();observe(null);scheduleRetry();return;
      }
      observe(value.page);activate(value,map);
      if(!map||!state.unwatch)scheduleRetry();
      else{clearTimeout(state.bootstrap);state.bootstrap=0;}
    }catch(e){deactivate();observe(null);scheduleRetry();}
  }
  function schedule(){
    if(!state.destroyed&&!document.hidden&&!state.frame)state.frame=requestAnimationFrame(refresh);
  }
  function pause(){
    state.generation++;
    cancelAnimationFrame(state.frame);state.frame=0;
    clearTimeout(state.bootstrap);state.bootstrap=0;
    clearTimeout(state.clock);state.clock=0;
    stopLocate();observer.disconnect();state.observed=undefined;state.observedState=undefined;
    state.observedHandle=undefined;state.observedButtons=undefined;state.modal=null;
    if(state.unwatch)state.unwatch();
    state.unwatch=null;state.vm=null;
  }
  function resume(){state.attempt=0;if(!document.hidden)schedule();}
  function visibility(){if(document.hidden)pause();else resume();}
  function onRoute(){pause();deactivate();state.failedMap=null;state.landingAttempts=0;resume();}
  function onClick(event){
    if(document.hidden||!state.active)return;
    var target=event.target&&event.target.closest?event.target:null;
    if(!target)return;
    var value=contract();
    if(!value){deactivate();return;}
    var rules=target.closest('.runing-handle__nav');
    if(rules&&rules.querySelector('[src*="icon-run-hegebiaozhun"]'))resetRulesReminder();
    var acknowledged=target.closest('.runing-modal-pass .modal_green');
    var dismissed=target.closest('.runing-handle__tips-icon');
    if(acknowledged&&acknowledged.textContent.trim()==='我知道了'||dismissed){
      var kind=dismissed?'tips':'rules',current=reminder(kind,value);
      if(current){memory[kind]=current;persist();schedule();}
    }
    var button=target.closest('.dzhz-run-control');
    if(!button&&target.closest('[data-dzhz-replaced="refresh"]')&&unfinished(state.vm)){
      event.preventDefault();event.stopImmediatePropagation();return;
    }
    if(!button||!value.row.contains(button)){schedule();return;}
    event.preventDefault();event.stopImmediatePropagation();
    if(button.classList.contains('dzhz-run-locate'))startLocate(button,value);
    else if(!unfinished(state.vm))location.reload();
  }
  function accessible(el,label){
    var owned=el.getAttribute('data-dzhz-accessible');
    if(owned!==null)return;
    var attrs=[];
    [['title',label],['aria-label',label],['role','button'],['tabindex','0']].forEach(function(pair){
      if(!el.hasAttribute(pair[0])){el.setAttribute(pair[0],pair[1]);attrs.push(pair[0]);}
    });
    el.setAttribute('data-dzhz-accessible',attrs.join(','));
  }
  function onKey(event){
    if(!state.active||document.hidden||event.repeat||!['Enter',' '].includes(event.key))return;
    var target=event.target;
    if(target&&target.matches('[data-dzhz-accessible]:not(button):not(uni-button)')){
      event.preventDefault();target.click();
    }
  }
  function updateTheme(value){
    var key=JSON.stringify(value);
    if(state.themeKey!==key){state.themeKey=key;renderStyle(value);}
    schedule();
  }
  function destroy(){
    pause();deactivate();state.destroyed=true;
    document.removeEventListener('click',onClick,true);
    document.removeEventListener('keydown',onKey);
    document.removeEventListener('visibilitychange',visibility);
    window.removeEventListener('hashchange',onRoute);
    window.removeEventListener('pagehide',pause);
    window.removeEventListener('pageshow',resume);
    var style=document.getElementById('dzhz-run-theme');if(style)style.remove();
    delete window.__dzhzRunUi;
  }
  function renderStyle(value){
    state.dark=!!value.dark;
    var bg=value.dark?'#0F1115':value.background,card=value.dark?'#1A1D23':'#FFFFFF';
    var tint=value.dark?'#1B2130':'#EDF1FF',line=value.dark?'#2A2F38':'#E4E6EA';
    var sub=value.dark?'#9AA2AE':'#6B7280',control=value.dark?'#303640':'#EDF1F5';
    var ink=value.dark?'#ECEEF2':'#353B46',brand=value.primary,fg=value.foreground;
    var scope='html[data-dzhz-run-ui="running"]';
    function mask(kind){
      return 'url("data:image/svg+xml,'+encodeURIComponent('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="black" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">'+icons[kind]+'</svg>')+'") center/24px 24px no-repeat';
    }
    function rule(selectors,body){
      return selectors.split(',').map(function(selector){
        selector=selector.trim();return selector==='html'?scope:scope+' '+selector;
      }).join(',')+'{'+body+'}';
    }
    var css=rule('uni-page-head','display:none!important')+
      rule('html','height:100%!important')+
      rule('body,uni-app,uni-page,uni-page-wrapper,uni-page-body','height:100%!important;min-height:100%!important')+
      rule('html,body,uni-page-body,.runing','background:'+bg+'!important;color:'+fg+'!important')+
      rule('uni-page-wrapper','--window-top:0px!important')+
      rule('uni-button','border-radius:20px!important')+
      rule('.runing-handle__btn--primary','background:'+brand+'!important;background-image:none!important')+
      rule('.runing-handle__btn--dark','background:'+control+'!important;color:'+ink+'!important')+
      rule('.runing-state__label,.runing-handle__item-pass','color:'+sub+'!important')+
      rule('.runing-state,.runing-handle__nav','background:'+card+'!important')+
      rule('.runing-state,.u-model,.runing-handle__tips','border-radius:20px!important')+
      rule('.runing-handle__item-label','color:'+fg+'!important')+
      rule('.runing','--dzhz-run-inset:10px')+
      rule('.runing-state','top:var(--dzhz-run-inset)!important;left:var(--dzhz-run-inset)!important;right:var(--dzhz-run-inset)!important;margin:0!important')+
      rule('.runing-state__num','color:'+fg+'!important')+
      rule('.runing-handle','background:transparent!important;border:0!important;box-shadow:none!important;border-radius:0!important;overflow:visible!important;left:var(--dzhz-run-inset)!important;right:var(--dzhz-run-inset)!important;bottom:var(--dzhz-run-inset)!important')+
      rule('.runing-handle__info','background:'+card+'!important;border:1px solid '+line+'!important;box-shadow:none!important;border-radius:20px!important;margin-top:0!important')+
      rule('.runing-handle__scroll,.runing-handle__btns','background:transparent!important')+
      rule('[data-dzhz-replaced],[data-dzhz-redundant-nav]','display:none!important')+
      rule('.runing-handle__btns[data-dzhz-locate]','display:grid!important;grid-template-columns:44px minmax(0,1fr) 44px;grid-auto-rows:48px;gap:12px;min-height:48px!important;height:48px!important;align-items:center!important')+
      rule('.runing-handle__btns[data-dzhz-actions="2"]','grid-template-columns:44px repeat(2,minmax(0,1fr))')+
      rule('.runing-handle__btns[data-dzhz-locate]>.runing-handle__btn','grid-row:1;grid-column:2;box-sizing:border-box!important;display:flex!important;align-items:center!important;justify-content:center!important;width:100%!important;max-width:292px!important;min-width:0!important;height:48px!important;min-height:48px!important;line-height:1.2!important;padding:0 8px!important;margin:0 auto!important;border-radius:24px!important;font-size:16px!important;text-align:center!important;white-space:nowrap!important;overflow-wrap:normal!important')+
      rule('.runing-handle__btns[data-dzhz-actions="2"]>.runing-handle__btn~.runing-handle__btn','grid-column:3')+
      rule('.runing-handle__btns[data-dzhz-actions="2"]>.runing-handle__btn','font-size:16px!important;padding:0 4px!important')+
      rule('.runing-handle__btn-label','box-sizing:border-box!important;display:flex!important;align-items:center!important;justify-content:center!important;width:100%;min-height:48px!important;height:100%!important;line-height:1.2!important;padding:0 4px!important;text-align:center!important;white-space:nowrap!important')+
      rule('.dzhz-run-control','position:absolute!important;box-sizing:border-box;width:44px;height:44px;padding:10px;border:0;border-radius:50%;background:'+control+'!important;color:'+ink+'!important;display:flex;align-items:center;justify-content:center;cursor:pointer;-webkit-tap-highlight-color:transparent')+
      rule('.dzhz-run-control:active,.dzhz-run-control:disabled','opacity:.7')+
      rule('.dzhz-run-locate','position:relative!important;grid-column:1;grid-row:1;left:0!important')+
      rule('.dzhz-run-refresh','position:relative!important;grid-column:3;grid-row:1;right:0!important')+
      rule('.dzhz-run-control svg','display:block;width:24px;height:24px;flex:none;pointer-events:none')+
      rule('.dzhz-run-control[aria-busy=true] svg','animation:dzhz-run-locating 1s linear infinite')+
      '@keyframes dzhz-run-locating{to{transform:rotate(360deg)}}'+
      rule('.runing-map,.runing-map uni-map,.runing-map canvas','touch-action:none!important;overscroll-behavior:contain')+
      rule('.runing-handle__item','background:transparent!important')+
      rule('.runing-handle__tips','background:'+tint+'!important;border:0!important;box-shadow:none!important;margin-bottom:10px!important')+
      rule('.runing-handle__tips-tag,.runing-handle__tips uni-view[class*=tag]','border:0!important;background:'+tint+'!important;color:'+brand+'!important')+
      rule('.runing-handle__tips-txt','color:'+brand+'!important')+
      rule('.runing-handle__tips','align-items:center!important;gap:6px;line-height:1.5!important')+
      rule('.runing-handle__tips-txt','min-width:0;flex:1;line-height:1.5!important;overflow-wrap:anywhere')+
      rule('.runing-handle__tips-tag','flex-shrink:0')+
      rule('.runing-handle__tips-icon','position:relative;box-sizing:border-box!important;display:flex;align-items:center;justify-content:center;flex:0 0 36px;width:36px!important;height:36px!important;padding:0!important;margin-left:auto;border:0!important;border-radius:50%;background:transparent!important;color:transparent!important;font-size:0!important;cursor:pointer')+
      rule('.runing-handle__tips-icon>*','opacity:0!important')+
      rule('.runing-handle__tips-icon::after','content:"";position:absolute;inset:0;background:'+sub+';-webkit-mask:'+mask('close')+';mask:'+mask('close')+';pointer-events:none')+
      rule('.runing-handle__nav','box-sizing:border-box!important;width:44px!important;height:44px!important;line-height:44px!important;border-radius:50%!important;background:'+card+'!important;color:'+ink+'!important;border:1px solid '+line+'!important;cursor:pointer')+
      rule('.runing-handle__nav>.clock_icon_calc','display:block;width:24px!important;height:24px!important;margin:9px!important;border-radius:0!important')+
      rule('.runing-handle__nav[data-dzhz-icon="standards"]>[src],.runing-handle__nav[data-dzhz-icon="standards"]>img','opacity:0!important')+
      rule('.runing-handle__nav[data-dzhz-icon="standards"]::after','content:"";position:absolute;inset:0;background:currentColor;-webkit-mask:'+mask('standards')+';mask:'+mask('standards')+';pointer-events:none')+
      rule('.runing-handle__nav-tips,.nav-tip,.zp','background:'+card+'!important;color:'+fg+'!important;border:1px solid '+line+'!important;border-radius:8px!important')+
      rule('.runing-handle__nav-arrow','border-right-color:'+card+'!important')+
      rule('.dzhz-run-control:focus-visible,[data-dzhz-accessible]:focus-visible','outline:2px solid '+brand+'!important;outline-offset:3px')+
      rule('#dzhz-window-hint','margin:0 3px 10px;padding:9px 12px;border-radius:14px;font-size:12px;line-height:1.5;display:flex;gap:8px;align-items:flex-start;'+(value.dark?'background:rgba(251,191,36,.16);color:#F5C451':'background:rgba(245,158,11,.12);color:#A16207'))+
      rule('.u-model,.uni-modal','background:'+card+'!important;color:'+fg+'!important;border-radius:20px!important;overflow:hidden!important;box-shadow:0 18px 48px rgba(0,0,0,.28)!important')+
      rule('.u-mode-center-box','box-sizing:border-box!important;width:min(328px,calc(100vw - 32px))!important;max-width:calc(100vw - 32px)!important;background:transparent!important;box-shadow:none!important;border-radius:0!important')+
      rule('.u-model__title,.u-model__content,.modal-content,.runing-modal-pass__des,.uni-modal__title,.uni-modal__bd','color:'+fg+'!important')+
      rule('.subcolor,.u-model__content__message,.u-modal-con','color:'+sub+'!important;line-height:1.6!important;overflow-wrap:anywhere')+
      rule('.u-model__footer','display:flex!important;gap:12px;flex-wrap:wrap;padding-left:20px!important;padding-right:20px!important')+
      rule('.u-model__footer__button,.modal .u-model__footer .u-model__footer__button,.u-model__footer__button .u-btn','box-sizing:border-box;min-width:0!important;min-height:44px!important;height:auto!important;line-height:1.5!important;padding:10px 12px!important;margin:0!important;flex:1!important;border-radius:24px!important;background:'+control+'!important;color:'+ink+'!important;border-color:'+line+'!important;overflow-wrap:anywhere')+
      rule('.u-model__footer__button:last-child,.modal .u-model__footer .u-model__footer__button:last-child,.u-model__footer__button:last-child .u-btn','background:'+brand+'!important;color:#FFFFFF!important;border-color:'+brand+'!important')+
      rule('.modal-btns','align-items:center!important')+
      rule('.modal-btn','display:flex!important;align-items:center!important;justify-content:center!important;height:48px!important;min-height:48px!important;line-height:1.25!important;padding:0 8px!important;font-size:14px!important;text-align:center!important;white-space:nowrap!important;overflow-wrap:normal!important;word-break:keep-all!important')+
      rule('.u-model__footer__button','display:flex!important;align-items:center!important;justify-content:center!important;height:48px!important;min-height:48px!important;line-height:1.25!important;padding:0 8px!important;font-size:14px!important;text-align:center!important;white-space:nowrap!important')+
      rule('.u-model__footer__button .u-btn','display:flex!important;align-items:center!important;justify-content:center!important;height:100%!important;line-height:1.25!important;text-align:center!important')+
      rule('.modal-btns .u-button,.uni-modal__btn','background:transparent!important;color:'+brand+'!important')+
      rule('.uni-modal__btn','display:flex!important;align-items:center!important;justify-content:center!important;height:48px!important;min-height:48px!important;line-height:1.25!important;padding:0 8px!important;font-size:14px!important;text-align:center!important;white-space:nowrap!important')+
      rule('.uni-modal__ft','border-top:1px solid '+line+'!important;background:transparent!important')+
      rule('.uni-modal__btn_primary,.uni-modal__btn--primary','color:'+brand+'!important;font-weight:600!important')+
      rule('.uni-modal__btn:after','border-color:'+line+'!important')+
      rule('.runing-mask','background:'+bg+'!important')+
      rule('.runing-mask__txt,.runing-mask__txt *','color:'+brand+'!important')+
      rule('.modal-btns','gap:12px!important;margin-left:0!important;margin-right:0!important;flex-wrap:wrap')+
      rule('.modal-btn','box-sizing:border-box!important;border-radius:24px!important;font-weight:600!important;min-width:0!important;overflow-wrap:anywhere')+
      rule('.modal-btn--primary,.modal_green','background:'+brand+'!important;color:#FFFFFF!important;border:0!important')+
      rule('.modal-btn--default','background:transparent!important;color:'+fg+'!important;border:1px solid '+line+'!important')+
      // A live full-screen filter forces an offscreen compositing pass for every map frame.
      rule('uni-map','filter:none!important')+
      scope+'[data-dzhz-run-rules-acknowledged] .runing-modal-pass,'+
      scope+'[data-dzhz-run-tips-dismissed] .runing-handle__tips{display:none!important}';
    var style=document.getElementById('dzhz-run-theme');
    if(!style){style=document.createElement('style');style.id='dzhz-run-theme';document.head.appendChild(style);}
    style.textContent=css;
  }
  window.__dzhzRunUi={updateTheme:updateTheme,destroy:destroy};
  document.addEventListener('click',onClick,true);
  document.addEventListener('keydown',onKey);
  document.addEventListener('visibilitychange',visibility);
  window.addEventListener('hashchange',onRoute);
  window.addEventListener('pagehide',pause);
  window.addEventListener('pageshow',resume);
  updateTheme(theme);
  return true;
})
