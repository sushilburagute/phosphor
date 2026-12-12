// Pack the Android renderer's opaque WebP frames without transcoding.
import { readFileSync, writeFileSync } from 'node:fs'
function number(value, bytes) {
  const result = Buffer.alloc(bytes)
  result.writeUIntLE(value, 0, bytes)
  return result
}
function chunk(tag, data) {
  return Buffer.concat([Buffer.from(tag), number(data.length, 4), data, Buffer.alloc(data.length % 2)])
}
const dimensions = Buffer.concat([number(758, 3), number(359, 3)])
const data = [Buffer.from('WEBP'), chunk('VP8X', Buffer.concat([number(2, 4), dimensions])), chunk('ANIM', Buffer.alloc(6))]
for (let i = 0; i < 40; i++) {
  const frame = readFileSync(`app/build/reports/reel/${i}.webp`)
  let offset = 12
  while (offset + 8 <= frame.length && frame.toString('ascii', offset, offset + 4) !== 'VP8 ') {
    const size = frame.readUInt32LE(offset + 4)
    offset += 8 + size + size % 2
  }
  if (offset + 18 > frame.length || frame.readUInt16LE(offset + 14) !== 759 ||
      frame.readUInt16LE(offset + 16) !== 360) throw Error('Expected an opaque 759x360 lossy frame')
  data.push(chunk('ANMF', Buffer.concat([Buffer.alloc(6), dimensions, number(100, 3), number(2, 1), frame.subarray(offset)])))
}
writeFileSync('docs/screenshots/scenes.webp', chunk('RIFF', Buffer.concat(data)))
