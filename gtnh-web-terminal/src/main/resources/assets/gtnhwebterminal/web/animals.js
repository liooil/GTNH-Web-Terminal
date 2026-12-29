(() => {
  'use strict';
  const habitats = {
    PIG:['猪','林缘','泥地里有成对蹄印，树根被拱开。'],
    COW:['牛','水边','河岸泥沙上留下大片蹄印。'],
    SHEEP:['羊','草坡','灌木上挂着羊毛，草尖被啃平。'],
    CHICKEN:['鸡','灌丛','落叶下有刨痕和细小羽毛。']
  };
  const colors = {0:'白',6:'粉',7:'灰',8:'浅灰',12:'棕',15:'黑'};
  const time = ticks => {
    const s = Math.ceil(Math.max(0,ticks)/20);
    return s>=60 ? Math.floor(s/60)+'分'+s%60+'秒' : s+'秒';
  };
  const escape = s => String(s).replace(/[&<>"']/g, c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
  const label = a => (a.species==='SHEEP' ? colors[a.color] : '') + habitats[a.species][0]+' #'+a.id;
  const button = (op,text,id=0,off=false) =>
    '<button type="button" data-op="'+op+'" data-id="'+id+'" '+(off?'disabled':'')+'>'+text+'</button>';
  function mount({root,state,action,sync,locked}) {
    let data, pending=false, timer, generation=0, active=false, region='PIG', mode='wild', error='';
    const picks = {};
    root.innerHTML='<div role="status" class="pasture-msg"></div><div class="pasture-content"></div>';
    const message=root.firstChild, body=root.lastChild;
    const sites=()=> (state.snapshot?.claims||[]).filter(p=>p.active && p.built);
    const choices = {
      logs: /^(log2?)$/, feed:/^(reeds|carrot|wheat|wheat_seeds)$/, water:/water/i,
      bucket:/^bucket$/, shears:/^shears$/, hand:/.*/
    };
    function select(kind,title) {
      const slots=(state.inventory?.slots||[]).filter(s=>s.index<36 &&
        (kind==='hand' || (s.count && choices[kind].test((s.item||'').split(':').pop()))));
      if (kind==='hand') slots.sort((a,b)=>!!a.count-!!b.count);
      const chosen=slots.find(s=>String(s.index)===picks[kind])||slots[0];
      const art=chosen?.icon ? icon(chosen,'slot-icon') : '';
      return '<label>'+art+title+' <select data-kind="'+kind+'">'+(slots.length ? slots.map(s=>
        '<option value="'+s.index+'" data-stamp="'+escape(s.stamp)+'" '+(picks[kind]===String(s.index)?'selected':'')+'>#'+
        (s.index+1)+' '+escape(s.count ? (s.label||s.item)+' ×'+s.count : '空手')+'</option>').join('') :
        '<option value="">缺少可用物品</option>')+'</select></label>';
    }
    function wild(d) {
      const target=d.animals.find(a=>a.id===d.target);
      if(target) {
        const wait=d.readyAt>d.ticks, close=d.distance===0;
        return '<article><h4>'+label(target)+' · '+(target.age?'幼年，需两份诱饵':'成年')+'</h4>'+
          '<p>生命 '+target.hp+'　距离 '+d.distance+' 步　信任 '+d.trust+'</p>'+
          '<label>惊慌 '+d.fright+'/6 <progress max="6" value="'+d.fright+'"></progress></label>'+
          '<p>潜行每步 +1，击中后退一步，三只以上成体护群时惊慌 +3，否则 +2。达到 6 逃跑。静候减 3，投饵可直接接近。受伤时不能捕获。</p>'+
          (wait?'<b>下一步 · '+time(d.readyAt-d.ticks)+'</b>':'')+
          '<div>'+button('sneak','潜行一步',target.id,close||wait)+button('wait','静候 4 秒',target.id,!d.fright||wait)+button('leave','撤离',target.id)+'</div>'+
          select('feed','诱饵')+button('bait','投喂接近 ×1',target.id,wait)+
          button('capture',d.pen?'引入牧栏':'须先建栏',target.id,wait||!close||!d.pen||d.trust<(target.age?2:1))+
          select('hand','出手')+button('strike',close?'主动攻击':'隔步刺击 · 需木矛',target.id,wait||d.distance>1||!!target.age)+
          '<p>攻击消耗所选工具耐久。空手伤害 1。背包留空，满包不结算。撤离后野外伤势逐渐恢复。</p></article>';
      }
      const tabs=Object.keys(habitats).map(k=>'<button data-region="'+k+'" aria-pressed="'+(region===k)+'">'+habitats[k][1]+'</button>').join('');
      const h=d.herds[Object.keys(habitats).indexOf(region)], [name,place,clue]=habitats[region];
      if (!h) return tabs+'<article><h4>'+place+' · '+name+'的踪迹</h4><p>'+clue+'</p>'+button('scout','沿线索探索')+'</article>';
      const group=d.animals.filter(a=>!a.penned && a.species===region), adults=group.filter(a=>!a.age).length;
      return tabs+'<article><h4>'+name+'群 · '+group.length+'/6　成年 '+adults+' · 幼年 '+(group.length-adults)+'</h4>'+
        '<p>警觉 '+h.alarm+'/5 · '+(h.alarm?'每 30 秒降低一级，平静后恢复':group.length>=6?'已达承载量':
          (adults>=2?'预计新生 ':'预计邻区迁入 ')+time((adults>=2?3600:12000)-h.recovery))+'</p>'+
        '<p>留两只成体恢复更快。先追踪，再选择伏击、诱捕或撤离。投饵可用甘蔗、麦种、小麦、胡萝卜。</p>'+
        group.map(a=>'<section><b>'+label(a)+'</b> · '+(a.age?'幼年 '+time(a.age):'成年')+' · 生命 '+a.hp+
          '<div>'+button('track',d.readyAt>d.ticks?'整备中':'追踪',a.id,d.readyAt>d.ticks)+'</div></section>').join('')+'</article>';
    }
    function yard(d) {
      if(!d.pen) return '<article><h4>搭建牧栏</h4><p>用四根原木建围栏、料槽、水槽和蛋箱。牧栏绑定工坊，不改动 MC 方块。去野外用甘蔗等诱饵引入动物。</p>'+
        select('logs','原木')+button('build','建栏 · 同格原木 ×4')+'</article>';
      const animals=d.animals.filter(a=>a.penned), n=animals.length, mins=Math.floor(Math.min(d.food,d.water)/(n||1));
      const supply=!n?'等候引入动物':!d.fed?'暂停 · '+(d.food<n?'缺料 ':'')+(d.water<n?'缺水':''):
        '预计可供 '+time(mins*1200-d.ticks%1200);
      return '<article><h4>牧栏 '+n+'/'+d.capacity+' · '+supply+'</h4>'+
        '<div class="pen-map">'+Array.from({length:d.capacity},(_,i)=>{
          const a=animals[i];
          return '<span class="'+(!a?'vacant':a.separate?'isolated':a.species)+'">'+
            (a?habitats[a.species][0]+(a.age?'仔':'')+'<br>#'+a.id:d.hatch&&i===n?'孵化':'·')+'</span>';
        }).join('')+'</div>'+
        '<p>成体 '+animals.filter(a=>!a.age).length+'　幼畜 '+animals.filter(a=>a.age).length+'　'+(n>=d.capacity?'满栏，产速减半':'每分钟每只耗 1 料、1 水')+'</p>'+
        '<p>上次补给 '+(d.cared?time(d.ticks-d.cared)+'前':'尚无')+' · '+(d.grass?'草场可恢复羊毛':'羊毛再生需地板局部 (7,7) 草方块')+'</p>'+
        select('feed','草料 '+d.food+'/96')+button('feed','补料 +12')+select('water','饮水 '+d.water+'/96')+button('water','一桶水 +24')+
        '<p>甘蔗、小麦、麦种或胡萝卜均可。手动采集用陶桶装水。短缺暂停成长与生产，不饿死。</p>'+
        '<div>蛋箱 '+d.eggs+'/16 '+button('collect','收蛋',0,!d.eggs)+button('incubate',d.hatch?'孵化 '+time(d.hatch):'留蛋孵化',0,!d.eggs||!!d.hatch)+'</div>'+
        '<p>留蛋需两只成年鸡。配对消耗同格饲料 ×2，自动选另一只就绪成体。时间按供给充足的有效运行时间估算。</p>'+
        (animals.some(a=>a.species==='COW')?select('bucket','空铁桶'):'')+
        (animals.some(a=>a.species==='SHEEP')?select('shears','剪刀'):'')+
        animals.map(a=>{
          const ready=!a.age&&!a.separate&&!a.rest;
          return '<section><b>'+label(a)+'</b> · '+escape(a.origin)+(a.parent?'（亲本 #'+a.parent+'）':'')+
            '<p>'+(a.age?'幼年 · 成长 '+time(a.age):a.separate?'隔离中':a.rest?'休养 '+time(a.rest):
              a.species==='CHICKEN'?'成年 · 下次产蛋 '+time(a.egg):'成年 · 可配对')+'</p>'+
            (a.species==='COW'?button('milk',a.milk?'泌乳 '+time(a.milk):'挤奶',a.id,!ready||!!a.milk||!d.fed):'')+
            (a.species==='SHEEP'?button('shear',a.wool?'长毛 '+time(a.wool):'剪毛',a.id,!!a.wool||!!a.age||a.separate||!d.fed):'')+
            (a.species!=='CHICKEN'?button('breed','配对 ×2',a.id,!ready||!d.fed):'')+
            button('separate',a.separate?'归群':'隔离',a.id)+button('release','放归',a.id)+button('butcher','屠宰',a.id,!!a.age||!!a.wool)+'</section>';
        }).join('')+button('dismantle','拆除空栏',0,!!n||!!d.eggs||!!d.hatch)+'</article>';
    }
    function draw(){
      message.textContent=error||data?.note||'选择一座运行中的工坊，建立个人野外记录。';
      if (!data) {body.innerHTML=button('refresh','重新读取');return;}
      const d=data;
      let html;
      if(!d.bound) html=(d.revision?'<p>原地暂停或已释放，可恢复原地或迁入。迁入保留全部个体和供给。</p>':'')+
        (sites().length?sites().map(p=>'<button data-op="settle" data-site="'+p.cx+','+p.cz+'">'+(d.revision?'迁入':'驻扎')+' ('+p.cx+', '+p.cz+')</button>').join(''):'先在「区块」建成并加载平台。');
      else {
        if(d.target) mode='wild';
        html='<div class="pasture-tabs"><button data-mode="wild" aria-pressed="'+(mode==='wild')+'">野外追踪</button>'+
          '<button data-mode="yard" aria-pressed="'+(mode==='yard')+'" '+(d.target?'disabled':'')+'>牧栏经营</button>'+
          '<small>工坊 '+d.cx+', '+d.cz+'</small></div>'+(mode==='wild'?wild(d):yard(d));
      }
      if(document.activeElement?.tagName!=='SELECT' || !body.contains(document.activeElement)) {
        if (body.dataset.last!==html) {body.innerHTML=html;body.dataset.last=html;}
      }
      body.inert=pending;
    }
    function later() {
      clearTimeout(timer);
      if(active) timer=setTimeout(()=>send('status'),data?.target?800:4000);
    }
    async function send(op,id=0,site='') {
      if (!active || pending) return;
      if (document.hidden || root.closest('[hidden]') || locked()) return later();
      const read=op==='status', gen=generation;
      const req={type:'ranch.'+op};
      if (!read) {
        const p=sites().find(c=>site ? c.cx+','+c.cz===site : c.cx===data.cx && c.cz===data.cz);
        if(!p){error='工坊已变化，请刷新';draw();return later();}
        Object.assign(req,{cx:p.cx,cz:p.cz,stamp:p.stamp,revision:data.revision,id});
        if(op==='scout') req.region=region;
        const kind=({bait:'feed',feed:'feed',breed:'feed',strike:'hand',build:'logs',milk:'bucket',water:'water',shear:'shears'})[op];
        if(kind){
          const opt=body.querySelector('[data-kind="'+kind+'"]')?.selectedOptions[0];
          if(!opt?.dataset.stamp){error='请先备好并选择所需物品';draw();return;}
          Object.assign(req,{slot:Number(opt.value),expectedFrom:opt.dataset.stamp});
        }
      }
      pending=true;
      clearTimeout(timer);
      if(!read) {error='';body.inert=true;}
      try {
        const result=await action(req);
        if(gen!==generation)return;
        data=result;
        if(!read) await sync(result.minRevision||0);
      }catch(e){
        if(gen!==generation)return;
        error=(!e.status||e.status===504)?'结果未确认，请核对背包和牧场，勿重复操作。':e.message;
        if(!read) await sync();
      }finally{
        if(gen===generation){pending=false;draw();later();}
      }
    }
    body.onchange=e=>{
      if(!e.target.dataset.kind)return;
      picks[e.target.dataset.kind]=e.target.value;
      e.target.blur();
      draw();
    };
    body.onclick=e=>{
      const b=e.target.closest('button');
      if(!b||b.disabled||pending)return;
      const {mode:tab,region:key,op,id,site}=b.dataset;
      error='';
      if(tab||key){if(tab)mode=tab;if(key)region=key;draw();return;}
      const warning=({release:'放归后需要重新诱捕',butcher:'屠宰不可撤销，失去种畜且不算猎杀',dismantle:'拆栏将失去剩余饲料、饮水和木料'})[op];
      if(warning&&!confirm(warning+(Number(id)?' · #'+id:'')+'，确定继续？'))return;
      send(op==='refresh'?'status':op,Number(id)||0,site);
    };
    function suspend(){if(!active)return;active=false;generation++;clearTimeout(timer);pending=false;data=null;body.dataset.last='';body.replaceChildren();}
    return {
      jump(next){mode=next;},
      render(){if(!active){active=true;message.textContent='读取牧场…';send('status');}else if(!pending)draw();},
      suspend,
      reset(){suspend();mode='wild';region='PIG';error='';Object.keys(picks).forEach(k=>delete picks[k]);}
    };
  }
  window.Animals={mount};
})();
