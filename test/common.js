const {spawn}=require('child_process'),mineflayer=require('mineflayer')
const sleep=ms=>new Promise(r=>setTimeout(r,ms))
exports.sleep=sleep
exports.Server=class{constructor(dir,java,args){this.dir=dir;this.java=java;this.args=args;this.log='';this.fails=0}
 ok(c,m){console.log((c?'PASS ':'FAIL ')+m);if(!c)this.fails++}
 say(c){this.p.stdin.write(c+'\n')}
 async until(re,ms,from=0){const t=Date.now();while(Date.now()-t<ms){const m=this.log.slice(from).match(re);if(m)return m;await sleep(100)}return null}
 async ask(c,re,ms=20000){const n=this.log.length;this.say(c);return this.until(re,ms,n)}
 async start(ms=240000){const t=Date.now();this.log='';this.p=spawn(this.java,this.args,{cwd:this.dir});this.p.stdout.on('data',d=>this.log+=d);this.p.stderr.on('data',d=>this.log+=d)
  let dead=false;this.p.on('exit',()=>dead=true);while(!/Done \(/.test(this.log)&&!dead&&Date.now()-t<ms)await sleep(200)
  if(!/Done \(/.test(this.log)){console.log(this.log.slice(-4000));this.p.kill('SIGKILL');throw Error('server did not start')}console.log('  started in',Math.round((Date.now()-t)/1000)+'s')}
 async stop(){await new Promise(r=>{const k=setTimeout(()=>{this.ok(false,'server had to be killed');this.p.kill('SIGKILL');r()},60000);this.p.on('exit',()=>{clearTimeout(k);r()});this.say('stop')})
  require('fs').writeFileSync(this.dir+'/test.log',this.log)}
 async join(port,version){const bot=mineflayer.createBot({host:'127.0.0.1',port:+port,username:'Tester',version,auth:'offline',checkTimeoutInterval:120000});bot.on('kicked',r=>console.log('KICKED',JSON.stringify(r)));bot.on('error',e=>console.log('BOTERR',e.message))
  await Promise.race([new Promise(r=>bot.once('spawn',r)),sleep(40000).then(()=>{throw Error('bot did not spawn')})]);await sleep(1000);return bot}}
