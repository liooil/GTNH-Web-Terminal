// Orientation reads the same paired snapshot and backpack as the workshop.
// Suggestions are destinations, never gameplay commands or completion flags.
window.FieldGuide = (() => {
  const titles = {Mining:'手动采集',Craft:'查合成计划',Building:'放置蓝图',Inspect:'检查器',Platform:'区块',
    Logistics:'背包',Hunt:'冒险',farm:'种植',trail:'区域野采',kitchen:'厨房',table:'餐桌',wild:'野外追踪',yard:'牧栏经营',refresh:'刷新核对'};
  const book = [
    ['原木 橡木','log','Mining','地表探索找树，选原木后长按。斧可提速，树源有限。工作台、箱和牧栏都要用。'],
    ['砂砾','gravel','Mining','手采砂砾，可用铲。带回后在合成中心查燧石，采砂砾本身不会直接给燧石。'],
    ['燧石','flint','Craft','查砂砾转燧石。工作台要两枚，炉要三枚，也用来制刀。','Mining'],
    ['泥土 农床','dirt','Mining','手采普通泥土。开一张床要同槽两块，另备种源。','farm'],
    ['木板','planks','Craft','用原木查计划。能否换木种看候选，留几根原木做箱子。','Mining'],
    ['木棍','stick','Craft','从木板查计划。镐、斧、铲和锄各用两根，木剑一根。'],
    ['工作台','crafting_table','Craft','随身格起步，常见材料为原木、燧石各二。完成后在蓝图放置才能使用三行配方。','Building'],
    ['箱子 储物','chest','Craft','工作台参考用料为原木四、木板四、燧石一。放置后从背包转存。','Building'],
    ['熔炉 普通炉','furnace','Craft','工作台参考用料为圆石六、燧石三。放置后选炉，分别放入原料和燃料，再取成品。','Building'],
    ['圆石','cobblestone','Mining','选能采圆石的镐，留意采掘等级和耐久。可烧石头或做楼梯。','Craft'],
    ['木炭 燃料','coal@1','Inspect','在普通炉核对原木烧炭，先试木板作燃料。煤与木炭的子类型不同。'],
    ['黏土球 粘土','clay_ball','Mining','地表找黏土。留作陶桶坯料，数量以计划为准。'],
    ['陶桶坯 未烧制','IguanaTweaksTConstruct:clayBucketUnfired','Craft','查黏土相关计划，再用普通炉烧成空陶桶。','Inspect'],
    ['空陶桶 水','IguanaTweaksTConstruct:clayBucketFired','Mining','烧好陶桶后选作取水工具。农园也能等集露，牧栏另需水。','Inspect'],
    ['陶制水桶 水','IguanaTweaksTConstruct:clayBucketWater','Mining','带空陶桶取水，供农园或牧栏补水。厨房只按配方认可的容器扣料与返还。','yard'],
    ['木盾','battlegear2:shield.wood','Craft','原木四、燧石四、圆石一。战前显式选盾，格挡会磨损。','Hunt'],
    ['皮盾','battlegear2:shield.hide','Craft','木盾加皮革、燧石各四。到冒险比较格挡和耐久。','Hunt'],
    ['木矛','battlegear2:spear.wood','Craft','线四、木棍二和皮革一。适合隔一步出手。','Hunt'],
    ['线 蜘蛛','string','Hunt','侦察找蜘蛛。胜利后有机会掉线，先腾背包，可做矛。'],
    ['皮革 牛','leather','wild','主动猎牛或牧栏成年牛取肉皮，可能没有皮革。做皮盾或矛。','yard'],
    ['羊毛','wool','yard','可狩猎有毛成年羊或在牧栏取肉。留种剪毛需剪刀，铁料链尚未验证。做床先核对白色。'],
    ['甘蔗 诱饵','reeds','Mining','找甘蔗点采集。可诱引或喂养，也可改用小麦、胡萝卜或小麦种子。','yard'],
    ['胡萝卜 种源','carrot','farm','田埂找种，留一根种下。余量可吃、投喂或扩种。','table'],
    ['马铃薯 土豆','potato','farm','野采后留种，普通炉烤熟再吃，也可查烤串。','Inspect'],
    ['烤马铃薯 烤土豆','baked_potato','Inspect','普通炉放马铃薯和燃料。取出后到餐桌看进食条件。','table'],
    ['烤马铃薯串 土豆','gregtech:gt.metaitem.02@32201','kitchen','查烤薯与木棍计划。请核对成品子类型。'],
    ['小麦种子 饲料','wheat_seeds','farm','田埂找种，收成时留种。种子和小麦都能喂牲畜。','yard'],
    ['小麦 饲料','wheat','farm','用小麦种子种植。先保留下一季种源，再分给料槽。','yard'],
    ['橡树苗','sapling@0','farm','选橡树野采，在农床种植。成树可收苹果。'],
    ['苹果','apple','farm','种橡树或苹果树，先保留树种。也可在餐桌进食。','table'],
    ['苹果树苗','harvestcraft:pamappleSapling','farm','不能直接野采。先育橡树取苹果，再到厨房查嫁接，最终配方未验证。'],
    ['浆果灌木 四色','Natura:BerryBush','farm','覆盆子、蓝莓、黑莓和马洛莓分四种，分别找种。可移栽。'],
    ['浆果 蓝莓 黑莓 覆盆子 马洛莓','Natura:berry','farm','种相应颜色灌木。做什锦莓要核对颜色和碗，园艺蓝莓是另一种。','kitchen'],
    ['茶树种子','harvestcraft:teaseedItem','farm','在种植页选茶树找种，叶子不能代替种子。'],
    ['葡萄种子','harvestcraft:grapeseedItem','farm','在种植页找种，繁种会放弃本季果实。'],
    ['园艺蓝莓种子','harvestcraft:blueberryseedItem','farm','选园艺蓝莓找种，不能用灌木代替。'],
    ['茶叶','harvestcraft:tealeafItem','farm','野采茶树种子并种植。泡茶前查看淡水和器皿条件。','kitchen'],
    ['葡萄 葡萄干','harvestcraft:grapeItem','farm','田埂寻葡萄种子。加工葡萄干先查厨房菜单及炉方。','kitchen'],
    ['蓝莓 园艺 冰沙','harvestcraft:blueberryItem','farm','找园艺蓝莓种源。冰沙配方另查雪球与软锤，勿混同灌木蓝莓。','kitchen'],
    ['雪球 雪坡','snowball','farm','在种植页选雪坡外出。没有雪地农床，等生境恢复再访。','kitchen'],
    ['木软锤','gregtech:gt.metatool.01@14','Craft','查六块板和柄的组合。看材料属性与剩余耐久，厨房会重验工具。','kitchen'],
    ['燧石刀','gregtech:gt.metatool.01@34','Craft','查燧石和木棍计划，注意工具材质与耐久。','kitchen'],
    ['碗','bowl','Craft','到合成中心核对木材与工具。什锦莓要备碗。','kitchen'],
    ['宏伟之木 银树 魔法原木','Thaumcraft:blockMagicalLog','trail','循迹古树坡或银叶溪，带斧。不同林地出不同木种。'],
    ['魔法树苗 银树苗','Thaumcraft:blockCustomPlant','trail','查勘两片林地，留意幼苗剩余，别把树苗当原木。'],
    ['流沙 湿地','BiomesOPlenty:mud@1','trail','湿地浅滩带铲，普通沙不能替代。'],
    ['竹子 竹林','BiomesOPlenty:bamboo','trail','竹林带斧，每趟总负重十六份。采后返程，等候恢复。'],
    ['白色床','etfuturum:white_bed','Craft','白羊毛和木板各三。可猎有毛的白羊，剪刀链尚未验证。'],
    ['木楼梯','oak_stairs','Craft','工作台查木板方案，核对木种。'],
    ['石楼梯','stone_stairs','Craft','工作台查圆石方案，先用镐手采圆石。'],
    ['淡水','harvestcraft:freshwaterItem','kitchen','陶制水桶转淡水的配方可能被移除。若菜单没有，请改用农园集露种蔬菜。'],
    ['开水','harvestcraft:boiledwaterItem','Inspect','先核对能否取得淡水，再查普通炉烧水。','kitchen'],
    ['茶','harvestcraft:teaItem','kitchen','查开水和茶叶的可用组合。淡水来源尚未验证。'],
    ['葡萄干','harvestcraft:raisinsItem','Inspect','查普通炉烧葡萄。种源在种植页。','farm'],
    ['什锦莓','Natura:berryMedley','kitchen','查一碗三莓或两碗四色组合，按实际菜单备料。'],
    ['蓝莓冰沙','harvestcraft:blueberrysmoothieItem','kitchen','查可用的蓝莓、雪球和榨汁工具。若只有机器配方，当前厨房无法加工。'],
    ['猪肉','porkchop','wild','主动猎取成年猪或牧栏取肉。用普通炉核对熟肉。','Inspect'],
    ['牛肉','beef','wild','主动猎牛或牧栏取肉。也可留种繁育。','Inspect'],
    ['鸡蛋','egg','yard','成年鸡在有水有料时产蛋，取走前考虑留蛋孵化。'],
    ...[['pickaxe','镐',3,'采圆石'],['axe','斧',3,'伐木或砍竹'],['shovel','铲',1,'挖砂砾与流沙'],['hoe','锄',2,'翻耕保水'],['sword','剑',2,'冒险近战']].map(
      ([kind,name,n,use])=>['木'+name+' 工具','wooden_'+kind,'Craft','工作台参考用料为木板 '+n+'、木棍 '+(kind==='sword'?1:2)+'。可用来'+use+'，用坏后重做。',kind==='hoe'?'farm':kind==='sword'?'Hunt':'Mining'])
  ];
  const id = raw => raw.includes(':') ? raw : 'minecraft:'+raw;
  function bagOf(inv) {
    const slots=(inv?.slots||[]).filter(s=>s.index<36&&s.item&&s.count>0);
    const count = raw => {
      const [item,meta]=id(raw).split('@');
      return slots.reduce((n,s)=>n+(s.item.toLowerCase()===item.toLowerCase() &&
        (meta===undefined || Number(meta)===(s.meta||0)) ? s.count : 0),0);
    };
    return {slots,count};
  }
  function suggest({snapshot:s,inventory:inv,error},interest) {
    const card=(title,why,to,material)=>({title,why,to,material});
    if(error) return [card('先核对存档','连接中断，结果不明的操作不要重发。刷新后检查背包和设施。','refresh')];
    if(!s || !inv || s.ready===false) return [card('正在读取工坊与背包','若长时间没有变化，请刷新。','refresh')];
    if(!s.progression) return [card('当前未开放个人工坊','可查看背包。请向服主确认工坊权限。','Logistics')];
    if(!inv.exists) return [card('建立空白背包','先到背包点击「创建空白背包」。不会赠送物品。也可以在首次申领时一起建档。','Logistics')];
    const claims=s.claims||[];
    if(!s.claimed) return [claims.length?card('恢复工坊','确认旧地或恢复加载，查看每块地的原因。暂停期间不会补产，释放不能重领免费平台。','Platform'):
      s.plotOffers?.length===0?card('暂无可申领地','区块页可核对候选位置，稍后刷新或联系服主检查配置。现有背包保留。','Platform'):
      s.starterAvailable===false?card('核对扩建用地','免费权益已使用，另建平台需要材料。先在区块页查看位置和预算。','Platform'):
      card('选一块地安家','在区块页选位置，再点「申领免费平台并保持加载」。露天平台会随申领建好。','Platform')];
    if(claims.length&&!claims.some(x=>x.active&&x.built)) return [card('先建好平台','当前没有已建成且运行的工坊。恢复原地或在区块页核对地板材料。','Platform')];
    const {slots,count:n}=bagOf(inv), nodes=s.nodes||[], g=s.homestead||{}, h=inv.hunt||{};
    const bench=nodes.some(x=>x.visualType==='bench'), furnace=nodes.find(x=>x.visualType==='furnace'&&!x.readOnly);
    const chest=nodes.find(x=>x.kind==='container'), tool=kind=>slots.some(x=>x.item.endsWith('_'+kind)&&x.durability?.remaining!==0);
    const craft=(title,why,key)=>card(title,why,'Craft',key);
    const put=(item,label)=>card('放置'+label,'背包里有'+label+'。在蓝图中选它，再在工坊选址并确认。','Building',item);
    const urgent=[];
    if(h.pendingLoot||['fighting','scout'].includes(h.state)) urgent.push(card(h.pendingLoot?'领取战利品':'继续遭遇',h.pendingLoot?'先整理背包再领取，不会重掷。':'看清意图和装备，准备不足可撤离。','Hunt'));
    if(g.tracking) urgent.push(card('继续追踪','处理眼前动物或先离开，再手采、冒险。','wild'));
    if(slots.length>=36) urgent.push(card('背包没有空格','先检查能否并堆，或转存到箱子，再领取产物。','Logistics'));
    if(s.stats?.truncated)return [card('设施清单不完整','先核对已放设施。清单受限时，导览可能漏掉已有工位，请勿重复放置。','Inspect')];
    if(g.stock&&!g.fed) urgent.push(card('给牧栏补给',g.stock+' 只动物，检查料槽和水槽。缺料会停产。','yard','reeds'));
    if(g.trail) urgent.push(card('继续野采','检查行程与负重。回程后才可另选路线。','trail'));
    function home(){
      if(!bench){
        if(n('crafting_table'))return put('crafting_table','工作台');
        if(n('log')<2)return card('找第一批原木','点「探索 48×48」，找到树后长按采集。按常见台方还差 '+(2-n('log'))+' 根原木，可再查替代木种。','Mining','log');
        if(n('flint')<2&&!n('gravel'))return card('采砂砾换燧石','工作台通常还需 '+(2-n('flint'))+' 枚燧石。先长按采砂砾，顺手带两块泥土开农床。','Mining','gravel');
        if(n('flint')<2)return craft('把砂砾制成燧石','工作台参考用量还差 '+(2-n('flint'))+' 枚。选候选并核对计划，缺砂砾可再手采。','flint');
        return craft('做第一张工作台','用随身格查计划。核对木种和数量，确认后再去蓝图放置。','crafting_table');
      }
      if(!furnace){
        if(n('furnace'))return put('furnace','熔炉');
        if(n('cobblestone')<6&&!tool('pickaxe'))return craft('备一把采石镐','台已放好。木镐通常要三板两棍，可展开计划查替代材料。','wooden_pickaxe');
        if(n('cobblestone')<6)return card('备圆石烧炉','按常见炉方还差 '+(6-n('cobblestone'))+' 块。手采选合适的镐，留意耐久。','Mining','cobblestone');
        return craft('合成普通炉','常见炉方还差 '+Math.max(0,3-n('flint'))+' 枚燧石。核对计划后放置。','furnace');
      }
      if(!chest)return n('chest')?put('chest','箱子'):craft('留出储物空间','箱子常用四根原木、四板和一枚燧石。放置后可转存。','chest');
      const used=furnace.slots||[], fuel=used.some(x=>x.index===1&&x.count)||furnace.burnTime>0;
      if(used.some(x=>x.index===2&&x.count))return card('取出炉中成品','选中熔炉，留出背包空间后取出。','Inspect');
      if(!fuel&&!n('planks')&&!n('coal'))return craft('留些炉用燃料','从原木查木板方案，带到普通炉核对燃料槽。','planks');
      const space=chest.capacity-(chest.slots||[]).length;
      return card('查看炉和储物箱',(space>=0?'箱内空格 '+space+'。':'')+(fuel?'已有燃料或余火，核对输入。':'试放木板作燃料，取成品前留出空格。'),'Inspect');
    }
    function food(){
      if(h.food<16&&slots.some(x=>x.canEat))return card('先补给','在餐桌核对饱食和近期饮食，再选择食物。','table');
      if(g.unavailable)return card('农牧记录待核对','暂时不要重复绑定或提交，刷新后仍异常请联系服主。','refresh');
      if(!g.running)return card('绑定一处农牧基地','在种植页选择运行中的工坊。农园与牧栏共用基地。','farm');
      if(g.survey)return card('查看田埂行程','回来后记得领取。失种还可以等生境恢复再找。','farm');
      if(g.ripe)return card('收成前先留种',g.ripe+' 床成熟。看清整季采收与取种的区别。','farm');
      if(g.planted&&g.light<9)return card('农床光照不足','当前 '+g.light+'，至少需要 9。等白天，检查工坊中心的遮挡。生长进度保留。','farm');
      if(g.dry)return card('有 '+g.dry+' 床缺水',g.water?'选床浇水。先翻耕能延长保湿。':'每运行一分钟集一份露水。也可用水桶补水，干床暂停生长。','farm');
      if(n('potato')>1&&furnace)return card('留种后烤马铃薯','留下一颗种薯，把余量和燃料放进普通炉。','Inspect','baked_potato');
      if(!g.beds&&n('dirt@0')<2)return card('备土开床','还差 '+(2-n('dirt@0'))+' 块普通泥土。手采后在种植页开床。','Mining','dirt');
      if(!g.beds)return card('开第一张农床','同槽两块普通泥土开床。田埂可寻胡萝卜或种薯。','farm');
      if(!g.planted)return card('播种并浇水',n('carrot')||n('potato')||n('wheat_seeds')?'先选对应作物，留一份作种。':'从田埂找胡萝卜或种薯，返程后领取。','farm');
      if(!g.pen)return card('种植间隙建牧栏','备四根原木，另备饲料和水，再引入动物。','yard','log');
      if(!g.stock)return card('寻找第一只动物','带甘蔗等诱饵，观察后接近，留意警觉。','wild','reeds');
      return card('把收成做成补给','厨房选菜看材料、容器和工位。饲料与种子要另留。','kitchen');
    }
    function wild(){
      const armed=tool('sword')||n('battlegear2:spear.wood');
      if(!armed&&g.running&&!g.survey&&!g.trail&&(tool('axe')||tool('shovel')))return card('带工具循迹','斧走林地，铲去湿地。每趟最多十六份。','trail');
      if(!bench&&!armed)return card('先看地表线索','手采里探索树和黏土。区域野采还要农牧基地与斧或铲。','Mining');
      if(!armed)return craft('为侦察备剑','木剑通常用两板一棍。出发前确认食物和耐久。','wooden_sword');
      if(h.canPlay===false)return card('检查身体状态','目前无法接战，先查看冒险说明和生命状态。','Hunt');
      return card('侦察后再决定',slots.some(x=>x.food)?'选择装备，查看敌方意图，危险时撤离。':'还没带补给，建议先在农园备好食物，再决定是否接战。','Hunt');
    }
    const lanes={home,food,wild};
    const ordered=[...urgent,lanes[interest](),...Object.keys(lanes).filter(k=>k!==interest).map(k=>lanes[k]())];
    return ordered.filter((v,i)=>ordered.findIndex(a=>a.to===v.to&&a.material===v.material)===i).slice(0,3);
  }
  function recovery(message, status) {
    if(!status||status>=500||/超时|未确认|网络/.test(message)) return ['结果待核对。先刷新并检查库存与现场，不要重复提交。','refresh'];
    if(/放不下|容量|包.*满|格.*满|空间|compatible space/.test(message))return ['空间不足。先并堆或转存到箱子，再核对待领取物。','Logistics'];
    if(/权限|申领|加载|区块|地块/.test(message)||status===403)return ['核对本人区块和运行状态。没有候选地请联系服主，勿释放旧地。','Platform'];
    if(/光照|农床|浇水|集露/.test(message))return ['缺光或缺水时作物暂停，进度保留。等白天或集露，再给干床浇水。','farm'];
    if(/饲料|诱饵|料槽/.test(message))return ['缺饲料会停产。手采甘蔗或种植小麦，另备饮水。','Mining'];
    if(/战斗|接战|遭遇|战利品/.test(message))return ['检查生命、装备和待领掉落。先处理当前遭遇或撤离。','Hunt'];
    if(/工作台|工位|放置/.test(message))return ['先在工坊正确放置工作台。专用工位不能用随身格替代。','Building'];
    if(/损坏|耐久|缺料|不足|配方|材料/.test(message))return ['检查工具耐久和材料，再重算计划。若本服无可执行配方，请改选其他成品。','Craft'];
    return ['状态可能已变化。刷新核对背包和设施，重新选择材料或槽位。','refresh'];
  }
  const manual=[
    ['工坊怎么用','在等距图选中箱子或炉查看内容。蓝图选物品、选址、核对材料后确认。长按手采，松开停止；工具会磨损。'],
    ['地块为什么停了','只管理在这里明确申领的区块。运行票让已建好的农牧基地计时。暂停或失票期间不补产，恢复后继续。释放不会退回免费资格，也不提供防拆保护。'],
    ['我和电脑共用什么','两端可同时或错时玩，共用背包、身体、工坊方块和任务进度。网页不会遥控角色。刚移动物品或换装备后，请刷新并重选槽位。'],
    ['出去找什么','地表、矿脉、区域野采、农床、牧栏与回合遭遇是独立模拟，不会挖掉地图上的矿或生成生物。产物和消耗进入真实背包。'],
    ['从一颗种子开始','绑定工坊，田埂找种，两块泥土开床，播种后浇水。光照至少 9。失种可等生境恢复。用收成投喂动物，或查厨房配方、到餐桌补给。'],
    ['先看再打','牧场观察群体，可诱引入栏或主动追猎。冒险先侦察，看距离和敌方意图，主动选武器、盾和食物。装备变化后重选，危险时撤离。'],
    ['查得到却做不了','背包详情的图鉴包括参考配方。合成中心和厨房只提供已接入工位的候选，重算计划才知道材料、工具、替代品和返件。铁板、剪刀和部分机器加工尚未验证。'],
    ['卡住了怎么办','满包先转存。断线后先刷新并核对背包、设施与待领物，切勿连点重试。任务地图可选，用来查看考试与奖励，关掉也能玩。']
  ];
  const esc=value=>String(value??'').replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
  const link=(to,material='')=>'<button type="button" data-go="'+to+'" data-key="'+esc(material)+'">'+titles[to]+' →</button>';
  function mount({root,state,go,request,sync}) {
    if(!root)return;
    const find=key=>root.querySelector('#guide'+key);
    let page='', pref='', problem=null, saving=false, generation=0, last='', initial=true;
    const search=find('Query'), body=find('Body'), results=find('Results');
    function reset(){
      generation++; pref=page=last=search.value=''; problem=null; saving=false; initial=true;
      results.replaceChildren(); root.hidden=true;
    }
    const topics={
      Mining:['原木','砂砾','圆石','陶桶'],Building:['工作台','箱子','熔炉'],Craft:['燧石','工具','木板','木棍'],
      Hunt:['木剑','木盾','木矛','线'],Animals:['饲料','水桶','羊毛','皮革'],
      Garden:['种子','泥土','水','茶','蓝莓','流沙','竹子'],Inspect:['燃料','马铃薯','陶桶']
    };
    function catalogue(){
      const q=search.value.trim().toLowerCase(), {count}=bagOf(state.inventory);
      const entries=book.filter(([name,key])=>(name+' '+id(key)).toLowerCase().includes(q) ||
        (q.includes(':')&&id(key).split('@')[0].toLowerCase()===q.split('@')[0]));
      const work=document.querySelector('#workTabs [aria-pressed=true]')?.dataset.work;
      const shortcuts=topics[work]||['原木','燧石','工作台','种子'];
      return '<div class="guideBar">'+shortcuts.map(word=>'<button type="button" data-source="'+word+'">'+word+'</button>').join('')+'</div>'+
        '<p>只数背包，未标子类型的合并计数，不判断材质。用量、替代与返件以本服计划为准。</p>'+
        (entries.length?entries.map(([name,key,to,use,other])=>'<article><strong>'+esc(name)+' · 持有 '+count(key)+'</strong><small>'+esc(id(key))+'</small><p>'+esc(use)+'</p>'+
          link(to,id(key))+(other?link(other,id(key)):'')+(to!=='Craft'&&other!=='Craft'?link('Craft',id(key)):'')+'</article>').join(''):
        '<article>暂未收录或来源未验证。铁加工等链路可能不完整。可查本服候选，无结果时请换其他材料。'+link('Craft',q)+'</article>');
    }
    function render(){
      root.hidden=false;
      if(initial&&state.snapshot){
        pref=state.snapshot.guidePref||(state.snapshot.claimed?'home:0':'home:1');
        if(!page&&pref.endsWith(':1'))page='next';
        initial=false;
      }
      const lane=(pref||'home:1').split(':')[0];
      root.querySelectorAll('[data-page]').forEach(b=>b.setAttribute('aria-expanded',String(page===b.dataset.page)));
      find('Fold').disabled=!page;
      body.hidden=!page;
      find('Filter').hidden=page!=='book';
      find('Lanes').hidden=page!=='next';
      root.querySelectorAll('[data-lane]').forEach(b=>b.setAttribute('aria-pressed',String(lane===b.dataset.lane)));
      const issue=state.error?[state.error,...recovery('',0)]:problem;
      const alert=find('Issue');
      alert.hidden=!issue;

      const alertText=issue?'<strong>'+esc(issue[0])+'</strong><p>'+esc(issue[1])+'</p>'+link(issue[2])+(state.error?'':'<button type="button" data-dismiss>知道了</button>'):'';
      if(alert.dataset.last!==alertText){ alert.innerHTML=alertText;alert.dataset.last=alertText; }
      const html=page==='book'?catalogue():page==='help'?manual.map(([title,hint])=>'<article><strong>'+title+'</strong><p>'+hint+'</p></article>').join(''):
        page==='next'?'<p>只带路，不代操作。完成后点「下一步」回看。手册随时可查。</p>'+
        suggest(state,lane).map(({title,why,to,material})=>'<article><strong>'+esc(title)+'</strong><p>'+esc(why)+'</p>'+link(to,material?id(material):'')+
          (material?'<button type="button" data-source="'+esc(id(material))+'">来源与用途</button>':'')+'</article>').join(''):'';
      if(last!==html){results.innerHTML=html;last=html;}
    }
    function reveal(next){
      page=next;render();root.parentElement.scrollTop=0;
    }
    function fail(message,status){
      problem=[String(message).slice(0,220),...recovery(message,status)];
      render();
      root.parentElement.scrollTop=0;
    }
    async function save(choice) {
      pref=choice; render();
      if(!state.player||!state.snapshot||state.error||saving)return;
      const gen=generation;
      saving=true;
      try{
        await request('actions',{type:'guide.save',choice});
      }catch(e){
        if(gen===generation) fail('导览偏好尚未确认保存。',e.status);
        return;
      }finally{
        if(gen===generation)saving=false;
      }
      if(gen===generation&&choice!==pref)save(pref);
    }
    function lookup(key){
      search.value=key;reveal('book');
    }
    root.parentElement.addEventListener('click',event=>{
      const b=event.target.closest('button[data-source]');
      if(b)lookup(b.dataset.source);
    });
    root.onclick=e=>{
      const b=e.target.closest('button'); if(!b)return;
      const d=b.dataset,lane=(pref||'home:1').split(':')[0];
      if(d.page){reveal(d.page); if(d.page==='next'&&!pref.endsWith(':1'))save(lane+':1');}
      else if(b===find('Fold')){reveal('');save(lane+':0');}
      else if(d.lane)save(d.lane+':1');
      else if('dismiss' in d){problem=null;render();}
      else if(d.go){
        if(d.go==='refresh')return sync();
        if(!state.snapshot||state.error)return fail('请先刷新工坊。',0);
        if(state.busy)return fail('请等待当前操作完成。',409);
        const destination=['Logistics','Platform','Inspect'].includes(d.go)||state.snapshot.claimed?d.go:
          state.snapshot.progression?'Platform':'Logistics';
        reveal('');
        go(destination,d.key||'');
      }
    };
    search.oninput=render;
    find('Clear').onclick=()=>{lookup('');search.focus({preventScroll:true});};
    return {render,reset,lookup,fail,collapse(){if(page)reveal('');}};
  }
  return {mount,suggest,recovery,book};
})();
