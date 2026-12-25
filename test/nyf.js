// Usage: node nyf.js <server folder> <port> <minecraft version> <voice version, or 0 without voice chat> <java> <java arguments...>
const fs = require('fs'), path = require('path'), mineflayer = require('mineflayer')
const { Server, sleep } = require('./common.js'), voice = require('./voice.js')
const [dir, port, ver, voiceVersion, java, ...args] = process.argv.slice(2)
const skin = u => { const h = u.replace(/-/g, '').match(/.{8}/g).reduce((a, x) => a ^ parseInt(x, 16), 0) | 0; return ((h % 18) + 18) % 18 }
;(async () => {
  const s = new Server(dir, java, args)
  let V, F, seenActs = new Set(), statusLog = []
  try {
    const conf = path.join(dir, 'config'); fs.mkdirSync(path.join(conf, 'voicechat'), { recursive: true })
    fs.rmSync(path.join(conf, 'not_your_friend_refused.txt'), { force: true })
    fs.writeFileSync(path.join(conf, 'not_your_friend.properties'), 'enabled=false\nhealth=8\ndamage=6\nattackChance=1\nshortestVisit=45\nlongestVisit=45\nminMinutesBetween=oops\n')
    fs.writeFileSync(path.join(conf, 'voicechat/voicechat-server.properties'), `port=${+port + 1000}\n`)
    await s.start()
    for (const c of ['gamerule doDaylightCycle false', 'time set noon', 'weather clear', 'gamerule doMobSpawning false', 'gamerule keepInventory true', 'gamerule doImmediateRespawn true', 'gamerule naturalRegeneration false', 'difficulty normal', 'kill @e[type=!player]', 'fill -30 -60 -30 30 -55 30 air']) s.say(c)
    const join = async (n, tp) => {
      const b = mineflayer.createBot({ host: '127.0.0.1', port: +port, username: n, version: ver, auth: 'offline', checkTimeoutInterval: 120000 })
      Object.assign(b, { fakes: new Map(), lines: [], gone: [], swings: [], cracks: [], real: null })
      b.on('kicked', r => console.log('KICKED', n, JSON.stringify(r).slice(0, 300))); b.on('error', e => console.log('BOTERR', n, e.message))
      b.on('messagestr', m => b.lines.push({ m, at: Date.now() }))
      b.on('entitySpawn', e => { if (e.type === 'player' && e.uuid !== b.real) b.fakes.set(e.id, { id: e.id, name: e.username, uuid: e.uuid, at: e.position.clone(), track: [], born: Date.now(), sneaks: 0, held: new Set() }) })
      b.on('entityMoved', e => { const f = b.fakes.get(e.id); if (f) f.track.push({ p: e.position.clone(), at: Date.now() }) })
      b.on('entitySwingArm', e => b.swings.push({ id: e.id, at: Date.now() }))
      b.on('entityCrouch', e => { const f = b.fakes.get(e.id); if (f) f.sneaks++ })
      b.on('entityEquip', e => { const f = b.fakes.get(e.id); if (f && e.heldItem) f.held.add(e.heldItem.name) })
      b.on('entityGone', e => { if (b.fakes.has(e.id)) b.gone.push(e.id) })
      b._client.on('block_break_animation', p => b.cracks.push(p))
      await Promise.race([new Promise(r => b.once('spawn', r)), sleep(60000).then(() => { throw Error(n + ' did not spawn') })])
      s.say('gamemode survival ' + n); s.say(`tp ${n} ${tp}`)
      return b
    }
    F = await join('Friendly', '300.5 -60 0.5'); V = await join('Victim', '0.5 -60 0.5 90 0')
    V.real = F.player.uuid; F.real = V.player.uuid
    await sleep(1500); V.fakes.clear(); F.fakes.clear()
    s.ok(F.lines.some(l => /copies how you move and what you write.*copy false/.test(l.m)), 'players are told when they join, and how to refuse')
    let vv, fv
    if (+voiceVersion) {
      [vv, fv] = await Promise.all([voice.connect(V, +voiceVersion), voice.connect(F, +voiceVersion)])
      await fv.talk(Array.from({ length: 50 }, (_, i) => 'secret' + i)); await sleep(500)
    }
    const status = async () => { const m = await s.ask('notyourfriend status', /Fakes: \d+[^]*?Victim: [^\n]*/); return m ? m[0] : '' }
    if (+voiceVersion) {
      s.ok(/clips: 0/.test(await status()), 'a voice is not recorded without permission')
      F.chat('/notyourfriend voice true'); await sleep(700)
      await fv.talk(Array.from({ length: 50 }, (_, i) => 'whisper' + i), true); await sleep(300)
      s.ok(/clips: 0/.test(await status()), 'whispers are never recorded')
    }
    // ---- learning: the friend comes, jumps four times and crouches
    s.say('give Friendly diamond_pickaxe'); s.say('tp Friendly 4.5 -60 0.5 90 0'); await sleep(400)
    for (let i = 0; i < 4; i++) { F.setControlState('jump', true); await sleep(200); F.setControlState('jump', false); await sleep(500) }
    F.setControlState('sneak', true); await sleep(400); F.setControlState('sneak', false)
    V.chat('hello there'); await sleep(900); F.chat('yo whats up'); await sleep(900)
    V.chat('want to go mining?'); await sleep(900); F.chat('nah im scared of caves'); await sleep(900)
    if (+voiceVersion) { await fv.talk(Array.from({ length: 60 }, (_, i) => 'clip' + i)); await sleep(300); s.ok(/clips: 1/.test(await status()), 'with permission it is recorded') }
    const t0 = Date.now(); while (Date.now() - t0 < 6500) { F.swingArm('right'); await sleep(250) }
    s.say('summon zombie 8.5 -60 0.5 {NoAI:1b,Silent:1b,Tags:["m"],PersistenceRequired:1b,ArmorItems:[{},{},{},{id:"minecraft:iron_helmet",Count:1b,count:1}]}'); await sleep(6500); s.say('kill @e[tag=m]')
    s.say('damage Friendly 1 minecraft:player_attack by Victim'); await sleep(4500)
    for (let i = 0; i < 2; i++) { await F.look(i % 2 ? 0 : Math.PI, 0, true); F.setControlState('forward', true); await sleep(2500); F.setControlState('forward', false); await sleep(300) }
    const learned = (await status()).match(/Friendly: ([^\n]*)/)
    console.log('  ' + (learned && learned[1]))
    s.ok(learned && ['meeting', 'digging', 'monster', 'hurt'].every(w => learned[1].includes(w)) && /lines: 2/.test(learned[1]), 'movements are learned by situation, and chat too')

    const start = async (c = 'notyourfriend spawn Victim Friendly') => {
      V.fakes.clear(); V.gone = []
      const m = await s.ask(c, /on its way|too close[^\n]*|No hidden[^\n]*|refused[^\n]*|already there/)
      if (!m || !/on its way/.test(m[0])) return m ? m[0] : null
      const t = Date.now(); while (!V.fakes.size && Date.now() - t < 5000) await sleep(50)
      return [...V.fakes.values()][0]
    }
    s.ok(/too close/.test(await start()), 'refuses while the real friend is near')
    s.say('tp Friendly 300.5 -60 0.5'); await sleep(2000); F.fakes.clear()
    const reset = async () => { s.say('effect give Victim instant_health 1 5'); s.say('tp Victim 0.5 -60 0.5 90 0'); await sleep(1200) }
    const dist = id => V.entities[id] ? V.entities[id].position.distanceTo(V.entity.position) : NaN
    const until = async (c, ms) => { const t = Date.now(); while (Date.now() - t < ms) { if (c()) return true; await sleep(50) } return !!c() }

    // ---- a whole visit
    let k = await start(); if (!k || !k.id) throw Error('no fake: ' + k)
    s.ok(k.name === 'Friendly' && k.uuid !== F.player.uuid && skin(k.uuid) === skin(F.player.uuid), `it has the friend's name and standard skin (${skin(k.uuid)}), but its own id`)
    s.ok(k.at.distanceTo(V.entity.position) >= 11 && F.fakes.size === 0, `it starts ${k.at.distanceTo(V.entity.position).toFixed(1)} blocks away, and nobody else sees it`)
    const came = Date.now(); s.ok(await until(() => dist(k.id) <= 5.5, 45000), 'it walks up to the player'); console.log(`  after ${Date.now() - came} ms`)
    const poll = setInterval(() => s.say('notyourfriend status'), 1000)
    const met = Date.now(); await sleep(7500)
    const high = k.track.filter(p => p.at > met && p.p.y > -59.3).length, jumps = k.track.filter((p, i, a) => i && p.at > met && a[i - 1].p.y <= -59.5 && p.p.y > -59.5).length
    s.ok(high > 0 && jumps >= 3 && jumps <= 5, `it greets like the friend did: ${jumps} jumps`)
    if (process.env.TRACE) fs.writeFileSync(dir + '/greet.json', JSON.stringify(k.track.map(x => [x.at - met, ...[x.p.x, x.p.y, x.p.z].map(v => +v.toFixed(2))])))
    const n = V.lines.length; V.chat('hello'); await until(() => V.lines.slice(n).some(l => /^<Friendly> /.test(l.m)), 9000)
    s.ok(V.lines.slice(n).some(l => l.m === '<Friendly> yo whats up'), 'it answers like the friend did: ' + V.lines.slice(n).map(l => l.m).join(' | '))
    s.ok(!F.lines.some(l => /^<Friendly> yo whats up/.test(l.m) && l.at > met), 'only the player sees that')
    if (+voiceVersion) {
      vv.heard.length = 0; fv.heard.length = 0; await vv.talk(Array.from({ length: 40 }, (_, i) => 'question' + i)); await until(() => vv.heard.length >= 62, 5000); await sleep(400)
      const h = vv.heard.filter(x => x.data), id = k.uuid.replace(/-/g, '')
      s.ok(h.length === 60 && h.every((x, i) => x.data === 'clip' + i && x.sender === id), `it answers with the friend's voice, from its own mouth: ${h.length} pieces in ${h.length && h[h.length - 1].at - h[0].at} ms`)
      s.ok(!fv.heard.length, 'the friend does not hear it')
    }
    const m2 = V.lines.length; V.chat('do you want to go mining'); await until(() => V.lines.slice(m2).some(l => /^<Friendly> /.test(l.m)), 9000)
    console.log('  ' + V.lines.slice(m2).map(l => l.m).join(' | '))
    await V.look(0, 0, true)
    await until(() => V.lines.some(l => /Victim was slain by/.test(l.m)), 90000)
    clearInterval(poll)
    for (const x of s.log.matchAll(/a fake Friendly, (\w+)\/(\w+), (\d+) blocks away, (\d+)% wrong/g)) seenActs.add(x[1] === 'COMPANY' ? x[2] : x[1])
    console.log('  seen: ' + [...seenActs].join(' '))
    s.ok(['MIRROR', 'STARE', 'CREEP', 'AGAIN'].some(a => seenActs.has(a)) && seenActs.has('TURN'), 'it starts acting wrong, then turns')
    s.ok(V.lines.some(l => /Victim was slain by Friendly/.test(l.m)), 'it attacks, and the death message names the friend'); await sleep(1200); s.ok(V.gone.includes(k.id), 'then it is gone')
    let largest = 0; for (let i = 1; i < k.track.length; i++) largest = Math.max(largest, k.track[i].p.distanceTo(k.track[i - 1].p))
    s.ok(k.track.length > 100 && largest < 1.5 && k.track.every(t => t.p.y >= -60.01), `it moves smoothly (${k.track.length} updates, largest step ${largest.toFixed(2)})`)

    // ---- hitting it, over a ring of blocks it has to jump
    await reset(); for (const c of ['fill -8 -60 -8 8 -60 8 stone hollow', 'fill -7 -60 -7 7 -60 7 air', 'fill -10 -60 -10 10 -60 10 stone_slab keep']) s.say(c); s.say('fill -7 -60 -7 7 -60 7 air')
    k = await start(); if (!k || !k.id) throw Error('no second fake: ' + k)
    s.ok(await until(() => dist(k.id) <= 5.5, 45000), 'it climbs over blocks and slabs')
    if (process.env.TRACE) fs.writeFileSync(dir + '/track.json', JSON.stringify(k.track.map(x => [x.p.x, x.p.y, x.p.z].map(v => +v.toFixed(2)))))
    const reach = async () => { const e = V.entities[k.id]; if (!e) return false; if (dist(k.id) > 3) s.say(`execute as Victim at @s facing ${e.position.x} ${e.position.y} ${e.position.z} run tp @s ${e.position.x - 1.5} -60 ${e.position.z}`); await sleep(400); await V.lookAt(e.position.offset(0, 1.5, 0), true); V.attack(e); return true }
    V.swings = []; await reach(); await sleep(3000)
    s.ok(/COMPANY/.test(await status()) && V.health === 20, 'one hit can be an accident: it only reacts')
    for (let i = 0; i < 25 && !V.gone.includes(k.id); i++) { await reach(); if (V.health < 12) s.say('effect give Victim instant_health 1 5'); await sleep(500) }
    s.ok(V.gone.includes(k.id), 'it can be killed'); s.ok(V.cracks.every(c => c.destroyStage < 10 || c.destroyStage === 255 || c.destroyStage === -1), 'digging looks ok')
    // ---- being spoiled
    await reset(); k = await start(); if (k && k.id) { await sleep(1000); s.say('tp Friendly 20.5 -60 0.5'); await sleep(1500); s.ok(V.gone.includes(k.id), 'it vanishes when the real friend comes near') } else s.ok(false, 'third fake ' + k)
    s.say('tp Friendly 300.5 -60 0.5'); await sleep(800)
    // ---- alone
    await reset(); k = await start('execute as Victim run notyourfriend test'); s.ok(k && k.name === 'Victim', '/notyourfriend test makes a copy of yourself'); s.say('notyourfriend remove'); await sleep(500); s.ok(k && V.gone.includes(k.id), 'and remove works')
    // ---- refusing
    await reset(); k = await start(); F.chat('/notyourfriend copy false'); await sleep(1200); s.ok(k && V.gone.includes(k.id), 'it vanishes when the friend refuses')
    s.ok(/refused/.test(await start()) && /Friendly: refused/.test(await status()) && (+voiceVersion ? /clips: 0/.test(await status()) : true), 'and never comes back, with everything deleted')
    s.ok(fs.readFileSync(path.join(conf, 'not_your_friend_refused.txt'), 'utf8').trim() === F.player.uuid, 'the refusal is remembered after a restart')
    s.ok(await s.ask('execute unless entity @e[type=zombie] run say NOZOMBIE', /NOZOMBIE/, 8000), 'nothing was added to the world')
    V.quit(); F.quit(); await sleep(500); await s.stop()
    s.ok(/minMinutesBetween=20/.test(fs.readFileSync(path.join(conf, 'not_your_friend.properties'), 'utf8')), 'a bad setting is reset')
    const bad = s.log.split('\n').filter(l => /notyourfriend.*(Exception|Error)|Exception|not_your_friend.*failed/i.test(l) && !/voicechat.*(bind|host)|UnknownHost|session|MissingBridge/i.test(l))
    s.ok(!bad.length, 'no errors in the log ' + bad.slice(0, 3).join(' | ').slice(0, 400))
  } catch (e) { console.log('ERROR', e.stack.slice(0, 500)); s.fails++; fs.writeFileSync(dir + '/test.log', s.log); try { s.p.kill('SIGKILL') } catch {} }
  console.log(s.fails ? `${s.fails} FAILED` : 'ALL PASSED'); process.exit(s.fails ? 1 : 0)
})()
