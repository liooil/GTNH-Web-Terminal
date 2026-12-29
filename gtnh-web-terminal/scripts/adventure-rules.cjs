'use strict';
// Read declarations only. No game bootstrap, network or writing the installation.
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const {execFileSync}=require('node:child_process');
const root=path.resolve(__dirname,'..'),runtime=path.resolve(root,'../../play/gtnh-runtime');
const pack=process.env.GTWEB_PACK||path.join(runtime,'terminal-import-8767');
const home=process.env.GTNH_JAVA_HOME||path.join(runtime,'jdk/jdk-25.0.5.1+2');
const read=p=>fs.readFileSync(p,'utf8');
const mc=n=>read(path.join(root,'build/rfg/minecraft-src/java/net/minecraft',n+'.java'));
const src=n=>read(path.join(root,'src/main/java/dev/liooil/gtnhwebterminal',n+'.java'));
const mob=n=>mc('entity/monster/Entity'+n);
const stats=src('AdventureEnemy');
for(const [name,hp,power,interval,items] of [
  ['Zombie',20,3,20,['rotten_flesh']],['Spider',16,2,20,['string','spider_eye']],
  ['Skeleton',20,2,40,['arrow','bone']],['Enderman',40,7,20,['ender_pearl']],
  ['PigZombie',20,5,20,['rotten_flesh','gold_nugget']],['Ghast',10,6,60,['ghast_tear','gunpowder']]
]){
  assert(stats.includes('Entity'+name+'.class, '+hp+', '+power+', '+interval+')'));
  for(const item of items)assert(mob(name).includes('Items.'+item));
  assert(src('Battle').includes('case "'+name.toLowerCase()+'": return new String[]{'+items.map(x=>JSON.stringify(x)).join(',')+'}'),name);
}
for(const name of ['Zombie','Enderman','PigZombie'])assert.match(mob(name),/attackDamage\).setBaseValue\((3|7|5)\.0D/);
assert.match(mob('Zombie'),/super.getTotalArmorValue\(\) \+ 2/);
assert.match(mob('Spider'),/maxHealth\).setBaseValue\(16\.0D/);
assert.match(mob('Spider'),/nextInt\(3\) == 0/);
assert.match(mc('entity/EntityLiving'),/nextInt\(3\)/);
assert.match(mob('Skeleton'),/EntityAIArrowAttack\(this, 1.0D, 20, 60/);
assert.match(mob('Ghast'),/attackCounter = -40/);
assert.match(mc('entity/projectile/EntityLargeFireball'),/6\.0F/);
assert.match(mc('item/ItemBow'),/consumeInventoryItem\(Items.arrow\)/);
assert.match(mc('entity/projectile/EntityArrow'),/damage = 2\.0D/);
const bg=path.join(pack,'mods','battlegear2-1.6.9-backhand.jar');
const api=execFileSync(path.join(home,'bin/javap'),['-classpath',bg,...['ItemSpear','TwoHandedWeapon','ItemWeapon','ItemShield'].map(n=>'mods.battlegear2.items.'+n)],{encoding:'utf8',windowsHide:true});
for(const trait of ['IExtendedReachWeapon','extends mods.battlegear2.items.TwoHandedWeapon','extends net.minecraft.item.ItemSword','IShield'])assert(api.includes(trait));
const combat=['Battle','BattleStore','SpiderHunt','AdventureEnemy'].map(src).join('\n');
assert.doesNotMatch(combat,/setComplete\(|LivingDropsEvent|spawnEntityInWorld|\.getItemInUse\(|\.currentItem\b|dimensionId\(|\.getCurrentItem\(|TaskHunt|QuestDatabase|\.getQuest\(/);
console.log('PASS six vanilla declaration sets, drops, ranged bounds, Battlegear contracts, no avatar/quest shortcuts');
