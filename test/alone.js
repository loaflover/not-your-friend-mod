// Usage: node alone.js <server folder> <port> <minecraft version> <java> <java arguments...>   (no voice chat, one player, nobody types a command)
const fs = require('fs'), mineflayer = require('mineflayer'), { Server, sleep } = require('./common.js')
const [dir, port, version, java, ...args] = process.argv.slice(2)
;(async () => {
  const s = new Server(dir, java, args)
  try {
    fs.writeFileSync(dir + '/config/not_your_friend.properties', 'minMinutesBetween=1\nmaxMinutesBetween=1\n')
    await s.start(); s.say('difficulty normal'); s.say('gamerule doMobSpawning false')
    const b = mineflayer.createBot({ host: '127.0.0.1', port: +port, username: 'Solo', version, auth: 'offline', checkTimeoutInterval: 120000 }); let fake
    b.on('entitySpawn', e => { if (e.type === 'player' && e.username === 'Solo' && b.entity && e.id !== b.entity.id && e.position.distanceTo(b.entity.position) > 10) fake = e })
    await new Promise(r => b.once('spawn', r)); s.say('gamemode survival Solo'); s.say('tp Solo 0.5 -60 0.5'); const t = Date.now()
    while (!fake && Date.now() - t < 90000) await sleep(200)
    s.ok(fake, `it comes by itself after ${Math.round((Date.now() - t) / 1000)} s`)
    if (fake) { const w = Date.now(); while (fake.position.distanceTo(b.entity.position) > 5.5 && Date.now() - w < 30000) await sleep(100); s.ok(fake.position.distanceTo(b.entity.position) <= 5.5, 'and walks up') }
    const m = await s.ask('notyourfriend status', /Voice chat: \w+/); s.ok(m && /no$/.test(m[0]), 'works without voice chat')
    b.quit(); await sleep(500); await s.stop()
    s.ok(!/Exception/.test(s.log), 'no errors')
  } catch (e) { console.log('ERROR', e.stack.slice(0, 400)); s.fails++; try { s.p.kill('SIGKILL') } catch {} }
  console.log(s.fails ? `${s.fails} FAILED` : 'ALL PASSED'); process.exit()
})()
