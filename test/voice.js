// The smallest possible Simple Voice Chat client: enough to talk and to see what is heard.
const dgram = require('dgram'), crypto = require('crypto')
const uuidBytes = u => Buffer.from(u.replace(/-/g, ''), 'hex')
const varint = n => { const b = []; do { b.push(n > 127 ? n & 127 | 128 : n); n >>= 7 } while (n); return Buffer.from(b) }
const prefixed = b => Buffer.concat([varint(b.length), b])
const readPrefixed = (b, at) => { let n = 0, shift = 0, x; do { x = b[at++]; n |= (x & 127) << shift; shift += 7 } while (x & 128); return [b.subarray(at, at + n), at + n] }
exports.connect = (bot, version) => new Promise((resolve, reject) => {
  const heard = [], packetName = 'custom_payload'
  let key, uuid, sequence = 0
  const socket = dgram.createSocket('udp4')
  const seal = data => { const iv = crypto.randomBytes(12), c = crypto.createCipheriv('aes-128-gcm', key, iv); return Buffer.concat([iv, c.update(data), c.final(), c.getAuthTag()]) }
  const open = d => { const c = crypto.createDecipheriv('aes-128-gcm', key, d.subarray(0, 12)); c.setAuthTag(d.subarray(-16)); return Buffer.concat([c.update(d.subarray(12, -16)), c.final()]) }
  let port
  const send = (type, ...body) => socket.send(Buffer.concat([Buffer.from([255]), uuidBytes(uuid), prefixed(seal(Buffer.concat([Buffer.from([type]), ...body])))]), port, '127.0.0.1')
  const timer = setTimeout(() => reject(Error('voice chat did not answer')), 15000)
  socket.on('message', m => {
    const b = open(readPrefixed(m, 1)[0])
    if (b[0] === 6) send(9)
    if (b[0] === 10) { clearTimeout(timer); resolve(api) }
    if (b[0] === 8) send(8)
    if (b[0] >= 2 && b[0] <= 4) heard.push({ type: b[0], sender: b.subarray(17, 33).toString('hex'), data: readPrefixed(b, 33)[0].toString(), at: Date.now() })
  })
  bot._client.on(packetName, p => {
    if (p.channel !== 'voicechat:secret') return
    const d = p.data
    key = Buffer.from(d.subarray(0, 16)); port = d.readInt32BE(16); const u = d.subarray(20, 36).toString('hex'); uuid = u
    send(5, uuidBytes(uuid), key)
  })
  const api = {
    heard, close: () => socket.close(),
    /** One word is 20 ms. An empty one at the end means "stopped talking". */
    async talk (words, whisper = false) {
      const start = Date.now()
      for (let i = 0; i <= words.length; i++) {
        const seq = Buffer.alloc(8); seq.writeBigInt64BE(BigInt(sequence++))
        send(1, prefixed(Buffer.from(words[i] || '')), seq, Buffer.from([whisper ? 1 : 0]))
        await new Promise(r => setTimeout(r, Math.max(0, start + (i + 1) * 20 - Date.now())))
      }
    }
  }
  const v = Buffer.alloc(4); v.writeInt32BE(version)
  bot._client.write(packetName, { channel: 'minecraft:register', data: Buffer.from(['secret', 'request_secret', 'player_state', 'player_states', 'state', 'states', 'remove_state', 'add_category', 'remove_category', 'add_group', 'remove_group', 'joined_group'].map(n => 'voicechat:' + n).join('\0')) })
  bot._client.write(packetName, { channel: 'voicechat:request_secret', data: v })
})
