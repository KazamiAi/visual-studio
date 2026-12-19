<script setup>
import { computed, nextTick, onUnmounted, ref, watch } from 'vue'
import { AudioLines, CircleStop, FileAudio, Headphones, Mic, MicOff, Radio, Send, Volume2, Upload, X } from 'lucide-vue-next'
import { send } from './api'
import { listen, playSpeech, transcribe } from './audio'
import { connectRealtime, sendText } from './realtime'
import { expressions } from './portraits'
import LiveAvatar from './LiveAvatar.vue'

const props = defineProps({ studio: { type: Object, required: true } })
const emit = defineEmits(['notify'])
const expression = ref('neutral')
const state = ref('idle')
const messages = ref([{ role: 'assistant', text: props.studio.character.greeting }])
const entry = ref('')
const mouth = ref(null)
const scrollArea = ref(null)
const fileInput = ref(null)
const clip = ref(null)
const workingUpload = ref(false)
const microphone = ref(false)
const cloudConnected = ref(false)
const latency = ref(null)
const interruptions = ref(0)
const error = ref('')
const current = computed(() => expressions.find(option => option.id === expression.value)?.label || '平静')
const stateLabel = computed(() => ({ idle: '待机', listening: '正在聆听', speaking: '正在说话', thinking: '准备回复', connecting: '建立连接中' }[state.value]))
const quick = ['极光舱有什么？', '介绍旧航线档案室', '如果飞船突然提前到了呢？']
let connection
let cloudPending
let stopLocalMic
let stopVoice
let requestVersion = 0
let microphoneVersion = 0
let responseStart = 0
let cloudMessage = -1
let activeResponse
let expressionForReply = 'neutral'
let pendingToolResponse
let cloudInputId
let mounted = true
let lastExpression = 'neutral'
const cancelled = new Set()

function push(role, text) { messages.value.push({ role, text }); return messages.value.length - 1 }
watch(messages, () => nextTick(() => { if (scrollArea.value) scrollArea.value.scrollTop = scrollArea.value.scrollHeight }), { deep: true })

function resetExpression() {
  expressionForReply = 'neutral'
  expression.value = 'neutral'
}
function played(audible = true) {
  state.value = 'speaking'
  expression.value = expressionForReply
  if (!audible) latency.value = null
  if (responseStart && audible) {
    latency.value = Math.round(performance.now() - responseStart)
    responseStart = 0
  }
}
function ended() {
  mouth.value = null
  responseStart = 0
  resetExpression()
  state.value = microphone.value ? 'listening' : 'idle'
}
function makeReady() { state.value = microphone.value ? 'listening' : 'idle' }

function interrupt(sendCancel = true) {
  const active = state.value === 'speaking' || state.value === 'thinking'
  if (state.value === 'speaking') interruptions.value++
  requestVersion++
  stopVoice?.()
  stopVoice = null
  if (activeResponse) cancelled.add(activeResponse)
  if (cancelled.size > 80) cancelled.delete(cancelled.values().next().value)
  if (sendCancel && connection && active) {
    try {
      if (activeResponse) connection.send({ type: 'response.cancel', response_id: activeResponse })
    } catch { /* connection closed concurrently */ }
  }
  activeResponse = undefined
  pendingToolResponse = undefined
  cloudMessage = -1
  responseStart = 0
  ended()
}

function speak(text) {
  state.value = 'thinking'
  lastExpression = expressionForReply
  mouth.value = props.studio.speech.engine === 'vits' ? 0 : null
  stopVoice = playSpeech(text, props.studio.publishedVoice.voice, props.studio.speech.engine, expressionForReply, {
    onStart: played, onEnd: ended,
    onLevel: level => { mouth.value = level },
    onError: cause => { error.value = cause.message; ended() },
  })
}

function cloudEvent(event) {
  if (!mounted) return
  const type = event.type
  if (event.response_id && cancelled.has(event.response_id)) return
  if (type === 'input_audio_buffer.speech_started') {
    interrupt(false)
    state.value = 'listening'
  } else if (type === 'input_audio_buffer.speech_stopped') {
    cloudInputId = event.item_id
    responseStart = performance.now()
    state.value = 'thinking'
  } else if (type === 'conversation.item.input_audio_transcription.completed' && event.transcript?.trim()) {
    const text = event.transcript.trim()
    if (cloudMessage >= 0 && event.item_id === cloudInputId) messages.value.splice(cloudMessage++, 0, { role: 'user', text })
    else push('user', text)
  } else if (type === 'response.created') {
    activeResponse = event.response?.id
    cloudMessage = -1
  } else if (type === 'response.function_call_arguments.done' && event.name === 'set_expression') {
    let selected = 'neutral'
    try { selected = JSON.parse(event.arguments).expression } catch { /* use neutral */ }
    expressionForReply = expressions.some(option => option.id === selected) ? selected : 'neutral'
    pendingToolResponse = event.response_id
    connection?.send({ type: 'conversation.item.create', item: {
      type: 'function_call_output', call_id: event.call_id, output: '{"accepted":true}',
    } })
    if (state.value === 'speaking') expression.value = expressionForReply
  } else if (type === 'response.output_text.delta') {
    if (cloudMessage < 0) cloudMessage = push('assistant', '')
    messages.value[cloudMessage].text += event.delta || ''
  } else if (type === 'response.output_text.done') {
    if (cloudMessage < 0 && event.text) cloudMessage = push('assistant', event.text)
  } else if (type === 'response.done') {
    const response = event.response
    if (cancelled.has(response?.id)) return
    const output = response?.output || []
    const text = output.filter(item => item.type === 'message').flatMap(item => item.content || [])
      .filter(part => part.type === 'output_text').map(part => part.text).join('\n').trim()
    if (activeResponse === response?.id) activeResponse = undefined
    if (response?.id === pendingToolResponse && !text && response?.status === 'completed') {
      pendingToolResponse = undefined
      connection?.send({ type: 'response.create', response: { tool_choice: 'none' } })
    } else if (response?.status === 'completed' && text) {
      if (cloudMessage < 0) cloudMessage = push('assistant', text)
      else messages.value[cloudMessage].text = text
      speak(text)
    } else if (response?.status === 'failed') {
      error.value = '语音回复失败，请重试。'
      ended()
    } else if (state.value === 'thinking') {
      ended()
    }
  } else if ((type === 'error' || type === 'local.error') &&
      !['response_cancel_not_active', 'conversation_already_has_active_response'].includes(event.error?.code)) {
    error.value = '实时语音暂时不可用，请重新连接。'
    ended()
  }
}

async function cloud(mic) {
  if (connection && (!mic || connection.microphone)) return connection
  if (cloudPending) {
    await cloudPending
    if (connection && (!mic || connection.microphone)) return connection
  }
  connection?.close()
  connection = null
  cloudConnected.value = false
  state.value = 'connecting'
  const generation = microphoneVersion
  cloudPending = connectRealtime({ microphone: mic, onEvent: cloudEvent, onDisconnect: () => {
    connection = null
    cloudConnected.value = false
    microphone.value = false
    ended()
    error.value = '语音连接已断开，可再次开启麦克风或发送消息。'
  } })
  try {
    const next = await cloudPending
    if (!mounted || generation !== microphoneVersion) {
      next.close()
      return null
    }
    connection = next
    cloudConnected.value = true
    microphone.value = next.microphone
    makeReady()
    return next
  } finally { cloudPending = null }
}

async function submit(text = entry.value, startedAt = performance.now()) {
  text = text.trim()
  if (!text || !mounted) return
  if (props.studio.mode === 'openai' && state.value === 'thinking') {
    error.value = '请等待当前回复，或先打断。'
    return
  }
  interrupt()
  error.value = ''
  if (text === entry.value.trim()) entry.value = ''
  const id = requestVersion
  push('user', text)
  try {
    if (props.studio.mode === 'openai') {
      const session = await cloud(false)
      if (id !== requestVersion || !session) return
      responseStart = performance.now()
      state.value = 'thinking'
      sendText(session, text)
    } else {
      state.value = 'thinking'
      responseStart = startedAt
      const reply = await send('/demo/chat', { text })
      if (id !== requestVersion || !mounted) return
      push('assistant', reply.text)
      expressionForReply = reply.expression
      speak(reply.text)
    }
  } catch (cause) {
    if (!mounted || id !== requestVersion) return
    error.value = cause.message
    if (!entry.value) entry.value = text
    ended()
  }
}

async function toggleMic() {
  if (microphone.value || state.value === 'connecting') {
    microphoneVersion++
    stopLocalMic?.()
    stopLocalMic = null
    connection?.close()
    connection = null
    cloudConnected.value = false
    microphone.value = false
    interrupt(false)
    return
  }
  error.value = ''
  if (props.studio.mode === 'local' && !props.studio.transcription) {
    error.value = '本地转写模型暂不可用，请先使用文字。'
    return
  }
  try {
    if (props.studio.mode === 'openai') await cloud(true)
    else {
      const myMic = ++microphoneVersion
      state.value = 'connecting'
      const close = await listen({
        onSpeaking: () => { interrupt(false); state.value = 'listening' },
        onRecording: async (blob, lastSound) => {
          const myRequest = requestVersion
          state.value = 'thinking'
          const result = await transcribe(blob, true)
          if (microphone.value && myMic === microphoneVersion && myRequest === requestVersion) await submit(result.text, lastSound)
        },
        onError: cause => { if (microphone.value && myMic === microphoneVersion) { error.value = cause.message; ended() } },
      })
      if (!mounted || myMic !== microphoneVersion) { close(); return }
      stopLocalMic = close
      microphone.value = true
      makeReady()
    }
  } catch (cause) {
    if (!mounted) return
    error.value = cause.name === 'NotAllowedError' ? '请在浏览器中允许麦克风访问。' : cause.message
    ended()
  }
}

async function attach(event) {
  const file = event.target.files?.[0]
  event.target.value = ''
  if (!file) return
  workingUpload.value = true
  error.value = ''
  clip.value = { name: file.name, text: '' }
  try {
    clip.value.text = (await transcribe(file, props.studio.mode === 'local')).text
  } catch (cause) { error.value = cause.message; clip.value = null }
  finally { workingUpload.value = false }
}

async function sendRecording() {
  const text = clip.value?.text.trim()
  if (!text) return
  clip.value = null
  await submit(text)
}

function playAudio() {
  const last = messages.value.findLast(item => item.role === 'assistant')
  if (!last?.text) return
  interrupt()
  error.value = ''
  expressionForReply = lastExpression
  speak(last.text)
}

onUnmounted(() => {
  mounted = false
  microphoneVersion++
  interrupt(false)
  stopLocalMic?.()
  connection?.close()
})
</script>

<template>
  <div class="page-head">
    <div><p class="context-label"><Radio :size="15" /> 星港展馆</p><h1>展台对话</h1><p class="page-sub">与虚拟引导员实时交流，探索星港的展品与故事。</p></div>
    <div class="version-chip"><Headphones :size="17" /> {{ studio.publishedVoice.id ? '声音版本 V' + studio.publishedVoice.id : '默认声音' }}</div>
  </div>
  <div class="exhibit-grid">
    <section class="stage panel" aria-label="角色展台" :data-expression="expression">
      <div class="stage-orbit orbit-one"></div><div class="stage-orbit orbit-two"></div>
      <div class="stage-label"><span class="live-dot" :class="{ energized: microphone || cloudConnected }"></span>{{ stateLabel }}</div>
      <div class="stage-expr" :key="current"><span class="expression-dot"></span>{{ current }}</div>
      <div class="portrait-zone">
        <LiveAvatar :model-id="studio.portrait.live2dId" :expression="expression" :speaking="state === 'speaking'"
          :mouth="mouth" :name="studio.character.name" />
      </div>
      <div class="stage-gradient"></div>
      <div class="stage-identity"><h2>{{ studio.character.name }}</h2><p>{{ studio.character.title }}</p></div>
      <div class="stage-meter" :class="{ moving: state === 'speaking' || microphone }" aria-hidden="true">
        <i v-for="(height, index) in [13,25,18,33,46,20,32,15,29,14,9,24,12]" :key="index" :style="{ height: height + 'px', animationDelay: -index * 80 + 'ms' }"></i>
      </div>
      <button class="stage-audio icon-button" type="button" aria-label="启用语音播放" title="启用语音播放" @click="playAudio"><Volume2 :size="17" /></button>
    </section>

    <section class="panel chat" aria-label="对话记录">
      <div class="section-header"><div class="section-icon"><AudioLines :size="19" /></div><div><h2>与{{ studio.character.name }}对话</h2><p>实时消息与字幕</p></div>
        <span class="mini-tag">{{ messages.length }} 条</span>
      </div>
      <div class="messages" ref="scrollArea" aria-live="polite">
        <article v-for="(item, index) in messages" :key="index" class="message" :class="item.role">
          <span class="speaker">{{ item.role === 'user' ? '你' : studio.character.name }}</span>
          <p>{{ item.text || '…' }}</p>
        </article>
      </div>
      <div class="chat-controls">
        <div v-if="messages.length < 3" class="questions"><button v-for="question in quick" :key="question" @click="submit(question)">{{ question }}</button></div>
        <div v-if="clip" class="transcript-box">
          <div class="transcript-title"><FileAudio :size="16" /> {{ clip.name }} <button class="icon-button" aria-label="取消录音" :disabled="workingUpload" @click="clip=null"><X :size="16" /></button></div>
          <p v-if="workingUpload">正在转写录音…</p>
          <template v-else><textarea v-model="clip.text" aria-label="转写文本" rows="2"></textarea><button class="button primary" @click="sendRecording">确认发送</button></template>
        </div>
        <p v-if="error" class="error-line" role="alert">{{ error }}</p>
        <form class="composer" @submit.prevent="submit()">
          <input v-model="entry" maxlength="800" placeholder="输入你想问的问题…" aria-label="输入提问" />
          <button class="icon-button send-button" aria-label="发送消息" :disabled="!entry.trim()"><Send :size="18" /></button>
        </form>
        <div class="action-row">
          <button class="button" :class="microphone ? 'secondary' : 'primary'" @click="toggleMic">
            <MicOff v-if="microphone" :size="16" /><Mic v-else :size="16" /> {{ microphone ? '关闭麦克风' : state === 'connecting' ? '取消连接' : '开启麦克风' }}
          </button>
          <button class="button secondary" @click="fileInput.click()" :disabled="workingUpload || !studio.transcription"><Upload :size="16" /> 上传录音</button>
          <button class="icon-button" aria-label="打断当前回复" title="打断当前回复" :disabled="state !== 'speaking' && state !== 'thinking'" @click="interrupt()"><CircleStop :size="19" /></button>
          <input ref="fileInput" class="sr-only" type="file" accept=".wav,.mp3,audio/wav,audio/mpeg" @change="attach" />
        </div>
      </div>
    </section>
  </div>
  <div class="status-strip panel">
    <span><Radio :size="15" /> {{ studio.mode === 'openai' ? 'GPT Realtime' : '本地语音与预设展品问答' }}</span>
    <span><AudioLines :size="15" /> 首响 <strong>{{ latency === null ? '—' : latency + ' ms' }}</strong></span>
    <span><Square :size="14" /> 已打断 <strong>{{ interruptions }}</strong></span>
  </div>
</template>
