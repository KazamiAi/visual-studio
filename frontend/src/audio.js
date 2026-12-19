import { api, upload } from './api'

export function playSpeech(text, voice, engine, expression, { onStart, onEnd, onError, onLevel }) {
  if (engine !== 'vits') return say(text, voice, onStart, onEnd, expression)
  const request = new AbortController()
  const audio = new Audio()
  let objectUrl
  let frame
  let buffer
  const stop = () => {
    request.abort()
    cancelAnimationFrame(frame)
    audio.pause()
    audio.removeAttribute('src')
    if (objectUrl) URL.revokeObjectURL(objectUrl)
    onLevel?.(0)
  }
  function meter() {
    if (request.signal.aborted) return
    if (buffer && onLevel) {
      const data = buffer.getChannelData(0)
      const begin = Math.floor(audio.currentTime * buffer.sampleRate)
      const end = Math.min(data.length, begin + Math.floor(.035 * buffer.sampleRate))
      let power = 0
      for (let i = begin; i < end; i += 4) power += data[i] ** 2
      onLevel(Math.min(1, Math.sqrt(power / Math.max(1, (end - begin) / 4)) * 5.5))
    }
    frame = requestAnimationFrame(meter)
  }
  const failed = cause => {
    if (!request.signal.aborted) { stop(); onError(cause) }
  }
  api('/voice/synthesize', { method: 'POST', body: { text, voice, expression }, signal: request.signal })
    .then(async blob => {
      if (request.signal.aborted) return
      if (onLevel) decode(blob).then(value => { buffer = value }).catch(() => {})
      objectUrl = URL.createObjectURL(blob)
      audio.src = objectUrl
      audio.onplaying = () => { onStart(true); if (onLevel) meter() }
      audio.onended = () => { stop(); onEnd() }
      audio.onerror = () => failed(new Error('无法播放合成后的语音。'))
      await audio.play()
    }).catch(cause => failed(cause.name === 'NotAllowedError' ? new Error('请点击展台的播放按钮以启用语音。') : cause))
  return stop
}

function say(text, voice, onStart, onEnd, expression) {
  if (!window.speechSynthesis || !window.SpeechSynthesisUtterance) {
    onStart(false)
    const timer = window.setTimeout(onEnd, Math.min(5000, text.length * 120))
    return () => window.clearTimeout(timer)
  }

  const utterance = new SpeechSynthesisUtterance(text)
  utterance.lang = 'zh-CN'
  const voices = speechSynthesis.getVoices().filter(item => item.lang.toLowerCase().startsWith('zh'))
  const index = { marin: 0, coral: 1, cedar: 2, sage: 3, mist: 4 }[voice.timbre] ?? 0
  if (voices.length) utterance.voice = voices[index % voices.length]
  const mood = voice.emotion === 'auto' ? expression : voice.emotion
  const emphasis = ({ smile: 1.5, surprise: 3 }[mood] || 0) * voice.emotionIntensity
  utterance.rate = voice.speed * (1 + emphasis * .025)
  utterance.pitch = Math.max(.5, Math.min(2, 2 ** ((voice.pitch + emphasis) / 12)))
  let finished = false
  let started = false
  const start = audible => { if (!finished && (!started || audible)) { started = true; onStart(audible) } }
  const end = () => { if (!finished) { finished = true; clearTimeout(timer); onEnd() } }
  const timer = setTimeout(end, Math.max(8000, text.length * 400))
  utterance.onstart = () => start(true)
  utterance.onend = end
  utterance.onerror = () => { start(false); setTimeout(end, Math.min(4000, text.length * 125)) }
  speechSynthesis.cancel()
  speechSynthesis.speak(utterance)
  const fallback = setTimeout(() => start(false), 350)
  return () => {
    finished = true
    clearTimeout(timer)
    clearTimeout(fallback)
    speechSynthesis.cancel()
  }
}

export async function decode(blob) {
  const context = new AudioContext()
  try { return await context.decodeAudioData(await blob.arrayBuffer()) }
  finally { await context.close() }
}

export async function asWav(blob) {
  const source = await decode(blob)
  if (source.duration > 60) throw new Error('录音请控制在 60 秒内。')
  const sampleRate = 16000
  const offline = new OfflineAudioContext(1, Math.ceil(source.duration * sampleRate), sampleRate)
  const bufferSource = offline.createBufferSource()
  bufferSource.buffer = source
  bufferSource.connect(offline.destination)
  bufferSource.start(0)
  const samples = (await offline.startRendering()).getChannelData(0)
  const bytes = new ArrayBuffer(44 + samples.length * 2)
  const view = new DataView(bytes)
  function tag(offset, value) {
    for (let i = 0; i < value.length; i++) view.setUint8(offset + i, value.charCodeAt(i))
  }
  tag(0, 'RIFF'); view.setUint32(4, bytes.byteLength - 8, true)
  tag(8, 'WAVE'); tag(12, 'fmt '); view.setUint32(16, 16, true)
  view.setUint16(20, 1, true); view.setUint16(22, 1, true)
  view.setUint32(24, sampleRate, true); view.setUint32(28, sampleRate * 2, true)
  view.setUint16(32, 2, true); view.setUint16(34, 16, true)
  tag(36, 'data'); view.setUint32(40, samples.length * 2, true)
  for (let i = 0; i < samples.length; i++) {
    const value = Math.max(-1, Math.min(1, samples[i]))
    view.setInt16(44 + 2 * i, value * (value < 0 ? 32768 : 32767), true)
  }
  return new Blob([bytes], { type: 'audio/wav' })
}

export async function transcribe(file, local) {
  if (file.size > 10 * 1024 * 1024) throw new Error('音频文件请控制在 10 MB 内。')
  if (!local) return upload('/transcribe', file)
  return upload('/transcribe?localOnly=true', await asWav(file), 'recording.wav')
}

export function waveform(buffer, count = 66) {
  const values = buffer.getChannelData(0)
  const step = Math.max(1, Math.floor(values.length / count))
  return Array.from({ length: count }, (_, bar) => {
    let peak = .04
    for (let i = bar * step; i < Math.min(values.length, (bar + 1) * step); i += 4) {
      peak = Math.max(peak, Math.abs(values[i]))
    }
    return peak
  })
}

export async function listen({ onSpeaking, onRecording, onError }) {
  const stream = await navigator.mediaDevices.getUserMedia({
    audio: { echoCancellation: true, noiseSuppression: true, autoGainControl: true },
  })
  const audio = new AudioContext()
  const analyser = audio.createAnalyser()
  analyser.fftSize = 1024
  audio.createMediaStreamSource(stream).connect(analyser)
  const samples = new Uint8Array(analyser.fftSize)
  let recorder
  let frames
  let heard = false
  let lastSound = 0
  let startedAt = 0
  let stopped = false
  let interval

  function record() {
    if (stopped) return
    recorder = new MediaRecorder(stream)
    frames = []
    heard = false
    startedAt = performance.now()
    recorder.ondataavailable = event => { if (event.data.size) frames.push(event.data) }
    recorder.onstop = () => {
      const blob = new Blob(frames, { type: recorder.mimeType })
      if (heard && blob.size && !stopped) Promise.resolve(onRecording(blob, lastSound)).catch(onError)
      record()
    }
    recorder.start()
  }

  const close = () => {
    if (stopped) return
    stopped = true
    clearInterval(interval)
    if (recorder?.state === 'recording') recorder.stop()
    stream.getTracks().forEach(track => track.stop())
    audio.close()
  }

  try {
    await audio.resume()
    record()
    interval = setInterval(() => {
      analyser.getByteTimeDomainData(samples)
      const level = Math.sqrt(samples.reduce((sum, value) => sum + ((value - 128) / 128) ** 2, 0) / samples.length)
      const now = performance.now()
      if (level > .035) {
        if (!heard) { heard = true; onSpeaking() }
        lastSound = now
      }
      if (recorder.state === 'recording' && ((heard && now - lastSound > 700) ||
          now - startedAt > (heard ? 17000 : 5000))) recorder.stop()
    }, 50)
    return close
  } catch (error) {
    close()
    throw error
  }
}
