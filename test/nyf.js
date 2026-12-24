const fs=require('fs'),path=require('path'),mineflayer=require('mineflayer');const {Server,sleep}=require('./common.js');const [dir,port,ver,java,...args]=process.argv.slice(2)
;(async()=>{const s=new Server(dir,java,args);let V,F;try{
 fs.mkdirSync(path.join(dir,'config'),{recursive:true});fs.writeFileSync(path.join(dir,'config/not_your_friend.properties'),'enabled=false\nhealth=3\ndamage=6\nminMinutesBetween=oops\n')
 await s.start();const st=await s.ask('notyourfriend status',/Fakes: \d+.*/);console.log('  '+(st&&st[0]));s.ok(st&&/Voice chat: yes/.test(st[0]),'works with Simple Voice Chat installed')
 for(const c of ['gamerule doDaylightCycle false','gamerule doMobSpawning false','gamerule keepInventory true','gamerule doImmediateRespawn true','gamerule naturalRegeneration false','difficulty normal'])s.say(c)
 const join=async n=>{const b=mineflayer.createBot({host:'127.0.0.1',port:+port,username:n,version:ver,auth:'offline',checkTimeoutInterval:120000});b.fakes=new Map();b.chat_=[];b.gone=[]
  b.on('kicked',r=>console.log('KICKED',n,JSON.stringify(r).slice(0,300)));b.on('error',e=>console.log('BOTERR',n,e.message));b.on('messagestr',m=>b.chat_.push(m))
  b.on('entitySpawn',e=>{if(e.type=='player'&&e.uuid!=b.real)b.fakes.set(e.id,{name:e.username,uuid:e.uuid,at:e.position.clone(),track:[]})});b.on('entityMoved',e=>{const f=b.fakes.get(e.id);if(f)f.track.push(e.position.clone())});b.on('entityGone',e=>{if(b.fakes.has(e.id))b.gone.push(e.id)})
  await Promise.race([new Promise(r=>b.once('spawn',r)),sleep(60000).then(()=>{throw Error(n+' did not spawn')})]);return b}
 F=await join('Friendly');V=await join('Victim');V.real=F.player?.uuid;F.real=V.player?.uuid
 for(const n of ['Friendly','Victim'])s.say('gamemode survival '+n);s.say('tp Victim 0.5 -60 0.5 90 0');s.say('tp Friendly 18.5 -60 -6.5 0 0');await sleep(2500)
 for(let i=0;i<3;i++){await F.look(i%2?0:Math.PI,0,true);F.setControlState('forward',true);await sleep(2500);F.setControlState('forward',false);await sleep(300)}
 s.ok(F.chat_.some(m=>/Nothing you say is recorded unless/.test(m)),'players are told about the voice option when they join')
 let m=await s.ask('notyourfriend spawn Victim Friendly',/on its way|too close[^\n]*|No hidden[^\n]*/);s.ok(m&&/too close/.test(m[0]),'refuses while the real friend is near')
 s.say('tp Friendly 300.5 -60 0.5');await sleep(2500);V.fakes.clear();F.fakes.clear();V.gone=[]
 const reset=async()=>{s.say('effect give Victim instant_health 1 5');s.say('tp Victim 0.5 -60 0.5 90 0');await sleep(1500);V.fakes.clear();V.gone=[]}
 const spawn=async()=>{const m=await s.ask('notyourfriend spawn Victim Friendly',/on its way|too close[^\n]*|No hidden[^\n]*/);if(!m||!/on its way/.test(m[0])){console.log('  spawn:',m&&m[0]);return null}const t=Date.now();while(!V.fakes.size&&Date.now()-t<5000)await sleep(50);const [id,f]=[...V.fakes][0]||[];return f?{id,...f,f}:null}
 const dist=id=>V.entities[id]?V.entities[id].position.distanceTo(V.entity.position):NaN
 const near=async(id,d,ms)=>{const t=Date.now();while(Date.now()-t<ms){if(dist(id)<=d)return true;if(V.gone.includes(id))return false;await sleep(50)}return false}
 let k=await spawn();s.ok(k&&k.name=='Friendly','a fake appears with the friend\'s name');if(!k)throw Error('no fake')
 s.ok(k.uuid!=F.player.uuid&&k.at.distanceTo(V.entity.position)>=11,'at a distance ('+k.at.distanceTo(V.entity.position).toFixed(1)+' blocks), with its own id')
 s.ok(F.fakes.size==0,'nobody else sees it');s.ok(Object.values(V.players).filter(p=>p.username=='Friendly').length<=2,'player list ok')
 s.ok(await near(k.id,5.5,45000),'walks up to the player');const tr=k.f.track;let jump=0;for(let i=1;i<tr.length;i++)jump=Math.max(jump,tr[i].distanceTo(tr[i-1]));s.ok(tr.length>20&&jump<1.5,`moves smoothly (${tr.length} updates, largest step ${jump.toFixed(2)})`);s.ok(tr.every(p=>p.y>=-60.01&&p.y<-58.7),'stays on the ground')
 let hurt=0;V.on('health',()=>{if(V.health<20)hurt++});const t=Date.now();while(!V.chat_.some(x=>/Victim was slain by/.test(x))&&Date.now()-t<75000)await sleep(100)
 s.ok(hurt>0,'attacks after a while');s.ok(V.chat_.some(x=>/Victim was slain by Friendly/.test(x)),'death message names the friend: '+V.chat_.filter(x=>/slain/.test(x)));await sleep(1500);s.ok(V.gone.includes(k.id),'and it is gone afterwards')
 await reset();k=await spawn();s.ok(!!k,'can come again');if(k){await near(k.id,4,45000);const t=Date.now();while(!V.gone.includes(k.id)&&Date.now()-t<20000&&V.entities[k.id]){await V.lookAt(V.entities[k.id].position.offset(0,1.5,0),true);V.attack(V.entities[k.id]);await sleep(700)}s.ok(V.gone.includes(k.id),'can be hit and killed')}
 await reset();k=await spawn();if(k){await sleep(1500);s.say('tp Friendly 20.5 -60 0.5');await sleep(2500);s.ok(V.gone.includes(k.id),'vanishes when the real friend comes near')}else s.ok(false,'third fake')
 s.say('tp Friendly 300.5 -60 0.5');await reset();k=await spawn();if(k){F.quit();await sleep(2500);s.ok(V.gone.includes(k.id),'vanishes when the real friend leaves the server')}else s.ok(false,'fourth fake')
 const z=await s.ask('execute unless entity @e[type=zombie] run say NOZOMBIE',/NOZOMBIE/,8000);s.ok(!!z,'nothing was added to the world')
 V.quit();await sleep(800);await s.stop();s.ok(/minMinutesBetween=20/.test(fs.readFileSync(path.join(dir,'config/not_your_friend.properties'),'utf8')),'bad setting is reset')
 const bad=s.log.split('\n').filter(l=>/notyourfriend.*(Exception|Error)|Exception.*|not_your_friend.*failed/i.test(l)&&!/voicechat.*(bind|host)/i.test(l));s.ok(!bad.length,'no errors in the log '+bad.slice(0,3).join(' | ').slice(0,400))
}catch(e){console.log('ERROR',e.stack.slice(0,400));s.fails++;fs.writeFileSync(dir+'/test.log',s.log);try{s.p.kill('SIGKILL')}catch{}}
console.log(s.fails?`${s.fails} FAILED`:'ALL PASSED');process.exit(s.fails?1:0)})()
