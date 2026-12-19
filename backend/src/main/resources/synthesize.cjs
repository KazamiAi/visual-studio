const fs = require('node:fs')
const path = require('node:path')
const { spawnSync } = require('node:child_process')
const { createInterface } = require('node:readline')

const [runtime] = process.argv.slice(2)
const sherpa = require(path.join(runtime, 'node_modules/sherpa-onnx-node'))
const ffmpeg = path.join(runtime, 'node_modules/@ffmpeg-installer/win32-x64/ffmpeg.exe')
const file = name => path.join(runtime, 'model', name)
const speakers = { marin: 0, coral: 1, cedar: 2, sage: 3, mist: 4 }
const emotions = {
  neutral: [0, 0, .07],
  smile: [1.5, .08, .22],
  surprise: [3, .06, .38],
}
const models = new Map()

function modelFor(stability) {
  const active = models.get(stability)
  if (active) {
    models.delete(stability)
    models.set(stability, active)
    return active
  }
  if (models.size === 2) models.delete(models.keys().next().value)
  const tts = new sherpa.OfflineTts({
    model: {
      vits: {
        model: file('model.onnx'),
        lexicon: file('lexicon.txt'),
        tokens: file('tokens.txt'),
        noiseScale: .8 - .266 * stability,
        noiseScaleW: 1 - .4 * stability,
      },
      numThreads: 4,
      provider: 'cpu',
    },
    ruleFsts: ['date.fst', 'phone.fst', 'number.fst'].map(file).join(','),
  })
  models.set(stability, tts)
  return tts
}

function synthesize({ request, output }) {
  const { text, voice, expression } = request
  const emotion = voice.emotion === 'auto' ? expression : voice.emotion
  const [intonation, pace, emphasis] = emotions[emotion] || emotions.neutral
  const strength = voice.emotionIntensity
  const speed = Math.min(2, voice.speed * (1 + pace * strength))
  const rendered = modelFor(voice.stability).generate({ text, sid: speakers[voice.timbre], speed })
  if (!rendered.samples?.length) throw new Error('No speech generated')
  if (!sherpa.writeWave(output, rendered)) throw new Error('Cannot write generated speech')

  const pitch = Math.max(-12, Math.min(12, voice.pitch + intonation * strength))
  const intensity = Math.round(emphasis * strength * 100) / 100
  if (!pitch && !intensity) return
  const rate = rendered.sampleRate
  const adjustedRate = Math.round(rate * 2 ** (pitch / 12))
  const filters = []
  if (adjustedRate !== rate) {
    filters.push('asetrate=' + adjustedRate, 'aresample=' + rate)
    filters.push('atempo=' + (rate / adjustedRate).toFixed(6))
  }
  if (intensity) filters.push('volume=volume=\'0.88+' + intensity + '*sin((if(isnan(t),0,t))*10)\':eval=frame', 'alimiter=limit=0.95')
  const result = spawnSync(ffmpeg, [
    '-nostdin', '-hide_banner', '-loglevel', 'error', '-y', '-i', output,
    '-af', filters.join(','), '-c:a', 'pcm_s16le', output + '.processed.wav',
  ], { timeout: 12000, windowsHide: true })
  if (result.status !== 0) throw new Error(String(result.stderr || result.error))
  fs.renameSync(output + '.processed.wav', output)
}

modelFor(.5)
createInterface({ input: process.stdin, crlfDelay: Infinity }).on('line', line => {
  try {
    synthesize(JSON.parse(line))
    process.stdout.write('starport:ok\n')
  } catch (error) {
    console.error(error)
    process.stdout.write('starport:error\n')
  }
})
