'use strict';
window.Garden = (() => {
  const esc = s => String(s??'').replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
  const btn = (op,label,id='',disabled=false) =>
    '<button type="button" data-g="'+op+'" data-id="'+esc(id)+'" '+(disabled?'disabled':'')+'>'+label+'</button>';
  const name = s => (s.icon ? icon(s,'slot-icon') : '')+esc(s.label||s.item)+(s.count>1?' ×'+s.count:'');
  const time = ticks => Math.max(0,Math.ceil(ticks/20))+' 秒';
  function mount({root,state,action,sync,locked}) {
    let active=false, busy=false, mode='farm', crop='CARROT', data, menu, plan, message='', timer, generation=0;
    const bag=()=> (state.inventory?.slots||[]).filter(s=>s.index<36 && s.count && s.stamp);
    const sites=()=> (state.snapshot?.claims||[]).filter(c=>c.active && c.built);
    const slots=(item)=>bag().filter(s=>item==='water'?/water/i.test(s.item): (s.item+'@'+(s.meta||0)).toLowerCase()===item.toLowerCase());
    const furnace=()=>state.snapshot?.nodes?.filter(n=>n.visualType==='furnace' && !n.readOnly)||[];
    function cost(op,label,id,key,n=1) {
      const s=slots(key).find(x=>x.count>=n);
      return btn(op,label+(s?' · #'+(s.index+1):' · 缺料'),id,!s);
    }
    const tools=kind=>bag().filter(s=>s.item.startsWith('minecraft:')&&s.item.endsWith('_'+kind));
    let toolSlot='';
    const picked=k=>tools(k).find(s=>String(s.index)===toolSlot)||tools(k)[0];
    function trails(){
      if(!data?.bound)return farm();
      const e=data.expedition;
      if(!e)return '请刷新工坊以读取路线';
      const wait=e.ready-data.ticks;
      return '<article><h4>工坊外的足迹 · '+e.load+' / 16</h4>'+
        '<p>首次查勘 15 秒。每趟可收 16 份，工具每份耗一点耐久。可提前返回，十秒后再出发。采后返程，留给林地五分钟恢复。满包时可先整理。</p>'+
        '<p>雪坡、果林和浆果种源请点「种植」。田埂和野采共用出行机会。</p></article>'+
        e.routes.filter(r=>e.site<0||e.site===r.id).map(r=>{
          const list=tools(r.tool), label=r.tool==='axe'?'斧':'铲', remaining=16-e.load;
          const source=['宏伟之木','银树','流沙','竹'][r.id];
          let h='<article><h4>'+esc(r.label)+' · '+source+' · '+label+' · '+r.seconds+' 秒</h4><p>'+esc(r.clue)+'</p>';
          if(r.known)h+='<p>'+esc(r.resource)+' · 余 '+r.left+(r.plants?' · 幼苗 '+r.plants:'')+
            (e.site<0&&r.recover?' · 恢复 '+time(r.recover):'')+'</p>';
          if(e.site<0)return h+btn('depart',wait>0?'返程 '+time(wait):r.known?'再访':'循迹',r.id,wait>0||r.left===0)+'</article>';
          if(wait>0)h+='<p>还需 '+time(wait)+'</p>';
          else if(e.scouting)h+=btn('enter','勘察后深入',r.id);
          else {
            h+=list.length?'<label>工具 <select data-tool>'+list.map(s=>'<option value="'+s.index+'" '+(picked(r.tool)===s?'selected':'')+'>#'+(s.index+1)+' '+esc(s.label)+'</option>').join('')+'</select></label>':'<p>带一把原版'+label+'，可在合成中心查木制工具。</p>';
            h+=btn('cut','采一份 · 3 秒',r.id,!list.length||!r.left||!remaining)+btn('bundle','采四份 · 8 秒',r.id,!list.length||r.left<4||remaining<4);
            if(r.plants)h+=btn('seedling','移取幼苗',r.id,r.left<2||!remaining);
          }
          return h+btn('return','返回工坊',r.id)+'</article>';
        }).join('');
    }
    root.onchange=e=>{if(e.target.hasAttribute('data-tool'))toolSlot=e.target.value;};
    function farm() {
      if (!data) return '读取地块…';
      if (!data.bound) return '<article><h4>建立农牧基地</h4>一处运行中的工坊可共用六床农园和牧场。迁入时保留原有动植物。<p>'+
        (sites().map(s=>btn('settle','绑定工坊 '+s.cx+' / '+s.cz,s.cx+','+s.cz)).join('')||'请在区块页领取地块、建成并开启运行。')+'</p></article>';
      const g=data.garden, find=k=>data.crops.find(c=>c.key===k), c=find(crop);
      const wait=(g.revisit[crop]||0)-data.ticks;
      return '<article><h4>田埂采集 · 每次一趟</h4><div class="g-kinds">'+data.crops.map(x=>
        btn('pick',esc(x.label),x.key,x.key===crop)).join('')+'</div><p>'+
        (c.seconds?esc(c.plant)+' · 库存 '+slots(c.plant).reduce((v,s)=>v+s.count,0)+' · '+c.seconds+' 秒成熟':'雪坡往返 60 秒，带回 4 个雪球')+
        '</p>'+(g.trip?btn('gather','领取'+esc(find(g.trip).label)+' · '+time(g.returnAt-data.ticks),0,g.returnAt>data.ticks)+btn('cancel','放弃本趟'):
          crop==='APPLE'?'橡树苗和苹果可在厨房查询嫁接配方。':btn('survey',wait>0?'生境恢复 '+time(wait):'寻找'+esc(c.label)+(c.seconds?'种源 · 30 秒':''),0,wait>0))+
        '<p>收取后三分钟可再找。先采泥土开床，选上方品种播种。胡萝卜、小麦和麦种可送往牧场。</p></article>'+
        '<article><h4>工坊 '+data.cx+' / '+data.cz+' · 光照 '+g.light+'/15 · 储水 '+g.water+'/48</h4>'+
        cost('fill','补一桶水 +24',0,'water')+'<p>每分钟集露一份，最多存六份。每份浇灌 120 秒，光照低于 9 暂停。时长只计运行时间。</p></article>'+
        '<div class="g-beds">'+g.beds.map((b,i)=>{
          const x=b&&find(b.crop);
          let html='<article><h4>床 '+(i+1)+' · '+(x?esc(x.label):b?'待播种':'未开垦')+'</h4>';
          if (!b) return html+cost('bed','开床 · 泥土 ×2',i,'minecraft:dirt@0',2)+'</article>';
          if (!x&&!b.tilled) html+=btn('till','翻耕 · 需锄',i,!tools('hoe').length);
          if (!x) html+=c.seconds?cost('sow','种下'+esc(c.label),i,c.plant):'请选可种植物';
          else {
            const ripe=b.growth>=x.seconds;
            html+='<progress value="'+b.growth+'" max="'+x.seconds+'"></progress><p>'+
              (ripe?'可采收':(g.light<9?'缺光 · ':!b.moisture?'缺水 · ':b.growth<x.seconds/2?'幼苗 · ':'生长 · ')+'还需 '+(x.seconds-b.growth)+' 秒')+'</p>';
            if (ripe) {
              if (!x.perennial) html+=btn('keep',x.root?'收 2 留 1':'收 3 留株',i);
              html+=btn('harvest',x.perennial?'摘果留株':'收 3 清床',i);
              if (!x.root) html+=btn('cut','本季只繁种',i);
            }
            if (x.perennial) html+=btn('lift','移栽回收',i);
          }
          return html+'<p>余水 '+b.moisture+' 秒</p>'+btn('water',b.tilled?'浇水 +180秒':'浇水',i,g.water<1||b.moisture>(b.tilled?420:480))+'</article>';
        }).join('')+'</div>';
    }
    function kitchen() {
      if (!menu) return '读取注册菜谱…';
      let h='<article><h4>备料台 · '+(menu.bench?'工作台已就绪':'随身合成')+'</h4>'+
        '<p>先选菜谱，核对材料后做一批。只展示已索引的注册配方。合成会动用留种和饲料，器皿按配方返还或磨损。</p>'+
        menu.dishes.map(d=>btn('plan',name(d),d.key)).join('');
      if (plan) h+='<section><h4>'+name(plan.output)+'</h4>'+plan.steps.map(s=>'<p>'+esc(s.station)+' ×'+s.times+' · '+
        s.inputs.filter(Boolean).map(i=>name(i)+(i.alternatives?' (可替换)':'')).join(' + ')+' → '+name(s.output)+'</p>').join('')+
        (plan.ready?btn('cook','确认制作这一批'):'<p>'+esc(plan.reason)+' '+plan.missing.map(i=>'<button type="button" data-source="'+esc(i.item)+'">查来源 · '+name(i)+'</button>').join(' ')+'</p>')+'</section>';
      h+='</article><article><h4>普通炉 · 原料与燃料各放一件</h4><p>试试马铃薯、葡萄、生肉或淡水。先查淡水配方，若本服支持，再烧陶桶、取水、制淡水、烧水泡茶。以菜单和炉方实际匹配为准。</p>';
      return h+(furnace().map((f,i)=>{
        const rows=menu.heat.map(row=>{
          const s=bag().find(x=>x.index===row.slot&&x.stamp===row.stamp);
          return !s?'':(row.result?btn('heat',name(s)+' → '+name(row.result),i+':'+row.slot):'')+
            (row.fuel?btn('fuel','燃料 · '+name(s),i+':'+row.slot):'');
        }).join('');
        return '<section>'+esc(f.label)+' · '+esc(f.progress)+' / '+esc(f.progressMax)+'<p>'+rows+'</p>'+
          f.slots.filter(s=>s.count).map(s=>btn('take','取回'+['原料','燃料','成品'][s.index]+' · '+name(s),i+':'+s.index)).join('')+'</section>';
      }).join('')||'请先在工坊放置普通炉。')+'</article>';
    }
    function table() {
      const v=state.inventory?.hunt;
      return '<article><h4>餐桌 · '+(v?'饱食 '+v.food+'/20 · 饱和 '+Number(v.saturation).toFixed(1)+' · 生命 '+v.health:'等待身体同步')+'</h4>'+
        '<p>每次消耗一件，与冒险共用食物历史。轮换食材可减少重复进食的收益衰减。特殊效果未适配时会保留食物。</p>'+
        (bag().filter(s=>s.food).map(s=>{
          const p=menu?.nutrition?.[s.index], info=p?.stamp===s.stamp?p:null;
          return btn('eat',name(s)+(info?.reason?' · '+esc(info.reason):s.canEat===false?' · 已饱':
            (info?' · 饱食 +'+info.food+' / 饱和 +'+info.sat.toFixed(1):'')+' · 吃一份'),s.index,!v||s.canEat===false||!!info?.reason);
        }).join('')||'背包中暂无食物。试着收获胡萝卜或烤马铃薯。')+'</article>';
    }
    function draw() {
      if (!active) return;
      root.innerHTML='<nav>'+btn('trail','野采',0,mode==='trail')+btn('farm','种植',0,mode==='farm')+btn('kitchen','厨房',0,mode==='kitchen')+
        btn('table','用餐',0,mode==='table')+btn('reload','刷新')+'</nav><div role="status">'+
        esc(message||(mode==='trail'?data?.expedition?.note:mode==='farm'?data?.garden?.note:'')||'食材来自共享背包。')+'</div>'+
        (mode==='trail'?trails():mode==='farm'?farm():mode==='table'?table():kitchen());
      root.inert=busy;
    }
    function poll() {
      clearTimeout(timer);
      if(active&&['trail','farm'].includes(mode)) timer=setTimeout(()=>run('read'),3000);
    }
    async function run(op,id) {
      if (!active||busy||locked()||document.hidden||root.closest('[hidden]')) return poll();
      const gen=generation;
      busy=true; root.inert=true; clearTimeout(timer);
      if(op!=='read') message='';
      try {
        let req;
        if (op==='pick') { crop=id; return; }
        if (['trail','farm','kitchen','table'].includes(op)) { mode=op; plan=null; }
        else if(op==='plan') {
          plan=null;
          const result=await action({type:'craft.plan',key:id,count:1});
          if(gen===generation) plan={...result,key:id};
          return;
        } else if (op==='cook') {
          req={type:'craft.execute',key:plan.key,count:1,planStamp:plan.planStamp};
          plan=null;
        } else if (op==='eat') {
          const s=bag().find(s=>s.index===+id);
          if(state.inventory.hunt.state==='fighting'&&!window.confirm('正在交战。进食会消耗一个回合，敌方将行动。继续？'))return;
          req={type:'hunt.eat',slot:s.index,stamp:s.stamp,token:state.inventory.hunt.token};
        } else if (['heat','fuel','take'].includes(op)) {
          const [i,k]=id.split(':').map(Number), f=furnace()[i], take=op==='take', dest=op==='heat'?0:1;
          const s=(take?f.slots:bag()).find(x=>x.index===k);
          req={type:'inventory.move',from:take?f.id:'player',to:take?'player':f.id,fromSlot:k,expectedFrom:s.stamp};
          if (!take) Object.assign(req,{count:1,toSlot:dest,expectedTo:f.slots.find(x=>x.index===dest)?.stamp||'empty'});
        } else if (op!=='read'&&op!=='reload') {
          const p=sites().find(s=>op==='settle'?s.cx+','+s.cz===id:s.cx===data.cx&&s.cz===data.cz);
          if (!p) throw Error('需要恢复工坊运行');
          req={type:op==='settle'?'ranch.settle':'ranch.garden.'+op,id:op==='settle'?0:+id,cx:p.cx,cz:p.cz,stamp:p.stamp,revision:data.revision};
          if(mode==='trail'&&op!=='settle')req.type='ranch.trail.'+op;
          if(op==='till'||mode==='trail'&&['cut','bundle'].includes(op)){
            const tool=op==='till'?tools('hoe')[0]:picked(data.expedition.routes[+id].tool);
            if(!tool)throw Error('请先准备合适工具');
            Object.assign(req,{slot:tool.index,expectedFrom:tool.stamp});
          }
          if (['survey','sow'].includes(op)) req.crop=crop;
          const item=({bed:'minecraft:dirt@0',sow:data.crops?.find(x=>x.key===crop)?.plant,fill:'water'})[op];
          if(item) {
            const s=slots(item).find(x=>x.count>=(op==='bed'?2:1));
            if (!s) throw Error('请重新核对材料');
            Object.assign(req,{slot:s.index,expectedFrom:s.stamp});
          }
        }
        if (req) {
          const result=await action(req);
          if(gen!==generation)return;
          if(req.type.startsWith('ranch.'))data=result;
          else message=op==='cook'?'制作完成，已放入背包。':op==='eat'?'已吃一份。':'已转移。';
          await sync(result.minRevision||0);
        } else if(op==='reload') {plan=null;await sync();}
        if(gen!==generation)return;
        if(['farm','trail'].includes(mode)&&!req) {
          const result=await action({type:'ranch.status'});
          if(gen===generation)data=result;
        }
        if(mode==='kitchen'||mode==='table'){
          const result=await action({type:'craft.menu'});
          if(gen===generation)menu=result;
        }
      } catch(e) {
        if(gen!==generation)return;
        message=e.status===504||e instanceof TypeError?'结果未确认，先刷新并核对背包。':e.message;
        if(op!=='read') await sync().catch(()=>{});
      } finally {
        if(gen===generation){busy=false;draw();poll();}
      }
    }
    root.onclick=e=>{
      const b=e.target.closest('[data-g]');
      if (!b||busy||b.disabled) return;
      const op=b.dataset.g;
      const warning=mode==='trail'?'':({cancel:'放弃收获后生境仍需三分钟恢复',lift:'回收植株会失去本季生长进度',cut:'只收种源，放弃本季果实',harvest:'将进行整季采收，非多年生作物会清床'})[op];
      if (warning&&!confirm(warning+'，继续？'))return;
      run(op,b.dataset.id);
    };
    function suspend(){active=false;generation++;busy=false;clearTimeout(timer);data=menu=plan=null;root.replaceChildren();}
    return {jump(next){if(!busy){mode=next;plan=null;if(active)run('read');}},
      render(){if(!active){active=true;draw();run('read');}else if(!busy)draw();},suspend,
      reset(){suspend();crop='CARROT';mode='farm';message='';}};
  }
  return {mount};
})();