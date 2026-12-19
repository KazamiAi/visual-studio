<script setup>
import { computed, nextTick, onDeactivated, onMounted, onUnmounted, ref, watch } from 'vue'
import { AudioLines, Check, ChevronDown, FileAudio, Headphones, History, LibraryBig, LoaderCircle, Pause, Play, Radio, Save, SlidersHorizontal, Upload, X } from 'lucide-vue-next'
import { api, assetUrl, send, upload } from './api'
import { decode, playSpeech, waveform } from './audio'
import { moods, pitchLabel, speedLabel, voiceLabel, voiceOptions } from './voices'

const props = defineProps({ studio: { type: Object, required: true }, voiceId: Number })
const emit = defineEmits(['reload', 'notify', 'open-library'])
const draft = ref({ ...props.studio.voiceDraft })
const libraryName = ref('')
const openedVoice = ref('')
const loadingVoice = ref(Boolean(props.voiceId))
const voiceLoadError = ref('')
const libraryError = ref('')
const testLine = ref('欢迎来到星港。极光舱即将开放，我们一起去看看吧。')
const activePreview = ref('')
const working = ref('')
const error = ref('')
const audioInput = ref(null)
const samplePlayer = ref(null)
const renderingPreview = ref(false)
const waves = ref([])
const duration = ref(0)
const sampleName = ref(draft.value.sampleId ? '已保存样音' : '')
const playingSample = ref(false)
const published = computed(() => props.studio.publishedVoice)
const changed = computed(() => JSON.stringify(draft.value) !== JSON.stringify(props.studio.voiceDraft))
const clipEnd = computed(() => draft.value.clipEnd ?? duration.value)
let stopSpeech
let previewSerial = 0
let alive = true

watch(() => draft.value.sampleId, loadSample)
onMounted(() => {
  if (props.voiceId) loadLibraryVoice()
  else loadSample()
})

async function loadLibraryVoice() {
  loadingVoice.value = true
  voiceLoadError.value = ''
  try {
    const saved = await api('/library/voices/' + props.voiceId)
    const sameSample = draft.value.sampleId === saved.voice.sampleId
    draft.value = { ...saved.voice }
    openedVoice.value = saved.name
    sampleName.value = saved.voice.sampleId ? '库中参考样音' : ''
    if (sameSample) loadSample()
  } catch (cause) { voiceLoadError.value = cause.message }
  finally { loadingVoice.value = false }
}

async function saveToLibrary() {
  if (working.value || !libraryName.value.trim()) return
  libraryError.value = ''
  working.value = '存入库中'
  try {
    const saved = await send('/library/voices', { name: libraryName.value.trim(), voice: draft.value })
    libraryName.value = ''
    emit('notify', '「' + saved.name + '」已存入声音库。')
  } catch (cause) { libraryError.value = cause.message }
  finally { working.value = '' }
}
onUnmounted(() => { alive = false; stopPreview() })
onDeactivated(stopPreview)

async function loadSample() {
  const id = draft.value.sampleId
  waves.value = []
  duration.value = 0
  playingSample.value = false
  if (!id) return
  try {
    const response = await fetch(assetUrl(id))
    if (!response.ok) throw new Error('样音已不可用。')
    const decoded = await decode(await response.blob())
    if (id !== draft.value.sampleId) return
    waves.value = waveform(decoded)
    duration.value = decoded.duration
  } catch { error.value = '无法读取样音波形，可以重新上传。' }
}

async function uploadSample(event) {
  const file = event.target.files?.[0]
  event.target.value = ''
  if (!file) return
  working.value = '上传中'
  error.value = ''
  try {
    if (file.size > 10 * 1024 * 1024) throw new Error('音频文件请控制在 10 MB 内。')
    const decoded = await decode(file)
    if (decoded.duration > 60 || decoded.duration < .1) throw new Error('请选择 0.1 至 60 秒的样音。')
    const asset = await upload('/assets/audio', file)
    Object.assign(draft.value, { sampleId: asset.id, clipStart: 0, clipEnd: Math.floor(decoded.duration * 100) / 100 })
    sampleName.value = file.name
  } catch (cause) { error.value = cause.message }
  finally { working.value = '' }
}

function stopPreview() {
  previewSerial++
  stopSpeech?.()
  stopSpeech = null
  renderingPreview.value = false
  samplePlayer.value?.pause()
  playingSample.value = false
  activePreview.value = ''
}

async function sample() {
  if (playingSample.value) { stopPreview(); return }
  stopPreview()
  await nextTick()
  if (!samplePlayer.value) return
  try {
    samplePlayer.value.currentTime = draft.value.clipStart || 0
    await samplePlayer.value.play()
    playingSample.value = true
  } catch { error.value = '浏览器无法播放这段样音。' }
}

function maybeStopSample() {
  if (samplePlayer.value && draft.value.clipEnd != null && samplePlayer.value.currentTime >= draft.value.clipEnd) {
    samplePlayer.value.pause()
    playingSample.value = false
  }
}

function preview(which) {
  const text = testLine.value.trim()
  if (!text) return
  const wasActive = activePreview.value === which
  stopPreview()
  if (wasActive) return
  activePreview.value = which
  error.value = ''
  const mark = previewSerial
  const voice = which === 'published' ? published.value.voice : { ...draft.value }
  renderingPreview.value = true
  const current = () => alive && mark === previewSerial
  stopSpeech = playSpeech(text, voice, props.studio.speech.engine, 'neutral', {
    onStart: () => { if (current()) renderingPreview.value = false },
    onEnd: () => { if (current()) stopPreview() },
    onError: cause => { if (current()) { error.value = cause.message; stopPreview() } },
  })
}

async function storeVoice(publish) {
  working.value = publish ? '发布中' : '保存中'
  error.value = ''
  try {
    const response = await send(publish ? '/voice/publish' : '/voice/draft', draft.value, publish ? 'POST' : 'PUT')
    draft.value = { ...(publish ? response.voice : response) }
    emit('reload')
    emit('notify', publish ? '新会话将使用声音版本 V' + response.id + '。' : '声音草稿已保存。')
  } catch (cause) { error.value = cause.message }
  finally { working.value = '' }
}

async function restore(version) {
  working.value = '回退中'
  error.value = ''
  try {
    stopPreview()
    const result = await send('/voice/versions/' + version.id + '/restore')
    draft.value = { ...result.voice }
    sampleName.value = draft.value.sampleId ? '已保存样音' : ''
    emit('reload')
    emit('notify', '新会话将恢复声音版本 V' + result.id + '。')
  } catch (cause) { error.value = cause.message }
  finally { working.value = '' }
}

function updateClipStart(event) { draft.value.clipStart = Math.min(Number(event.target.value), clipEnd.value - .01) }
function updateClipEnd(event) { draft.value.clipEnd = Math.max(Number(event.target.value), (draft.value.clipStart || 0) + .01) }
function clearSample() {
  stopPreview()
  Object.assign(draft.value, { sampleId: null, clipStart: null, clipEnd: null })
  sampleName.value = ''
}
function formatDate(value) { return new Date(value).toLocaleString('zh-CN', { dateStyle: 'short', timeStyle: 'short' }) }
</script>

<template>
  <div class="page-head"><div><p class="context-label"><AudioLines :size="15" /> 角色工作台</p>
    <h1>声音调试</h1><p class="page-sub">{{ openedVoice ? '正在调试库中声线「' + openedVoice + '」' : '上传参考样音，试听两版声音配置，选择适合角色的声线。' }}</p></div>
    <div class="version-chip"><Radio :size="17" /> {{ published.id ? '已发布 V' + published.id : '默认声音' }}</div>
  </div>
  <div v-if="loadingVoice || voiceLoadError" class="panel boot-panel">
    <LoaderCircle v-if="loadingVoice" class="spin" :size="22" /> {{ voiceLoadError || '正在读取库中声线…' }}
    <button v-if="voiceLoadError" class="button secondary" @click="loadLibraryVoice">重试</button>
  </div>
  <div v-else class="editor-grid voice-grid">
    <section class="panel editor-panel">
      <div class="section-header"><div class="section-icon"><SlidersHorizontal :size="19" /></div><div><h2>声音参数</h2><p>{{ studio.speech.engine === 'vits' ? '本地中文模型 · VITS' : '浏览器语音合成' }}</p></div><span v-if="changed" class="mini-tag">有修改</span></div>
      <div class="editor-body">
        <label>基础声线<div class="select-control"><select v-model="draft.timbre"><option v-for="item in voiceOptions" :key="item.value" :value="item.value">{{ item.text }}</option></select><ChevronDown :size="17" /></div></label>
        <label class="voice-slider">
          <span class="spread">音高<output>{{ pitchLabel(draft.pitch) }}</output></span>
          <input v-model.number="draft.pitch" type="range" min="-12" max="12" step="1" aria-label="音高" />
          <span class="slider-scale pitch-scale"><span>低沉</span><span>0 · 默认</span><span>尖锐</span></span>
        </label>
        <label class="voice-slider">
          <span class="spread">语速<output>{{ speedLabel(draft.speed) }}</output></span>
          <input v-model.number="draft.speed" type="range" min="0.5" max="2" step="0.1" aria-label="语速" />
          <span class="slider-scale speed-scale"><span>慢</span><span>1.0 · 正常</span><span>快</span></span>
        </label>
        <label>情感类型<div class="select-control"><select v-model="draft.emotion">
          <option v-for="mood in moods" :key="mood.id" :value="mood.id">{{ mood.text }}</option>
        </select><ChevronDown :size="17" /></div></label>
        <label class="voice-slider">
          <span class="spread">情感强度<output>{{ draft.emotionIntensity.toFixed(2) }}</output></span>
          <input v-model.number="draft.emotionIntensity" type="range" min="0" max="1" step="0.05" aria-label="情感强度" />
          <span class="slider-scale"><span>平淡</span><span>强烈</span></span>
        </label>
        <details v-if="studio.speech.stability" class="voice-advanced">
          <summary>表现力与音质<ChevronDown :size="16" /></summary>
          <label class="voice-slider">
            <span class="spread">声音稳定性<output>{{ draft.stability.toFixed(2) }}</output></span>
            <input v-model.number="draft.stability" type="range" min="0" max="1" step="0.05" aria-label="声音稳定性" />
            <span class="slider-scale"><span>更多变化</span><span>更稳定</span></span>
          </label>
        </details>
        <div><strong>参考样音</strong><p class="helper">可剪选片段，用于试听对照。</p></div>
        <button v-if="!draft.sampleId" class="upload-box" :disabled="!!working" @click="audioInput.click()"><Upload :size="22" /><span>上传样音<strong>WAV 或 MP3，最长 60 秒</strong></span></button>
        <div v-else class="sample-card">
          <div class="spread sample-top"><span><FileAudio :size="16" />{{ sampleName }}</span><button class="icon-button" aria-label="移除样音" @click="clearSample"><X :size="17" /></button></div>
          <div v-if="waves.length" class="waveform" aria-hidden="true"><i v-for="(bar,index) in waves" :key="index"
            :class="{ region: (index / waves.length * duration) >= (draft.clipStart || 0) && (index / waves.length * duration) <= clipEnd }"
            :style="{ height: Math.max(3, bar * 47) + 'px' }"></i></div>
          <div v-if="duration" class="form-row compact">
            <label>起点 {{ (draft.clipStart || 0).toFixed(2) }} 秒<input aria-label="样音试听起点" :value="draft.clipStart || 0" type="range" min="0" :max="duration" step=".01" @input="updateClipStart" /></label>
            <label>终点 {{ clipEnd.toFixed(2) }} 秒<input aria-label="样音试听终点" :value="clipEnd" type="range" min="0" :max="duration" step=".01" @input="updateClipEnd" /></label>
          </div>
          <audio ref="samplePlayer" :src="assetUrl(draft.sampleId)" preload="metadata" @timeupdate="maybeStopSample" @ended="playingSample=false"></audio>
          <button class="button secondary" @click="sample"><Pause v-if="playingSample" :size="16" /><Play v-else :size="16" /> {{ playingSample ? '暂停样音' : '试听样音片段' }}</button>
        </div>
        <input ref="audioInput" type="file" class="sr-only" accept=".mp3,.wav,audio/mpeg,audio/wav" @change="uploadSample" />
        <p class="error-line" role="alert" v-if="error">{{ error }}</p>
        <div class="action-row">
          <button class="button secondary" :disabled="!!working" @click="storeVoice(false)"><Save :size="17" /> 保存草稿</button>
          <button class="button primary" :disabled="!!working" @click="storeVoice(true)">
            <LoaderCircle v-if="working" class="spin" :size="17" /><Check v-else :size="17" /> {{ working || '发布声音' }}</button>
        </div>
      </div>
    </section>

    <div class="editor-stack">
      <section class="panel editor-panel">
        <div class="section-header"><div class="section-icon"><LibraryBig :size="19" /></div><div><h2>存入声音库</h2><p>保存当前参数和参考样音，供角色设计选用</p></div></div>
        <form class="editor-body" @submit.prevent="saveToLibrary">
          <label>声线名称<input v-model="libraryName" maxlength="64" placeholder="例如 星港夜场导览" /></label>
          <p v-if="libraryError" class="error-line" role="alert">{{ libraryError }}</p>
          <div class="action-row">
            <button class="button primary" :disabled="!!working || !libraryName.trim()"><Save :size="16" /> {{ openedVoice ? '另存入声音库' : '保存到声音库' }}</button>
            <button class="button secondary" type="button" @click="emit('open-library')"><LibraryBig :size="16" /> 查看声音库</button>
          </div>
        </form>
      </section>
      <section class="panel editor-panel">
        <div class="section-header"><div class="section-icon"><Headphones :size="19" /></div><div><h2>同台词试听</h2><p>使用展台相同的语音合成设置</p></div></div>
        <div class="editor-body">
          <label>测试台词<textarea v-model="testLine" rows="3" maxlength="240"></textarea></label>
          <div class="comparison"><div><strong>当前已发布</strong><small>{{ voiceLabel(published.voice.timbre) }} · {{ pitchLabel(published.voice.pitch) }} · {{ speedLabel(published.voice.speed) }}</small></div>
            <button class="button secondary" :disabled="!testLine.trim()" @click="preview('published')"><Pause v-if="activePreview==='published'" :size="16" /><Play v-else :size="16" /> {{ activePreview === 'published' ? '停止' : '试听' }}</button></div>
          <div class="comparison draft"><div><strong>调试草稿</strong><small>{{ voiceLabel(draft.timbre) }} · {{ pitchLabel(draft.pitch) }} · {{ speedLabel(draft.speed) }}</small></div>
            <button class="button secondary" :disabled="!testLine.trim()" @click="preview('draft')"><Pause v-if="activePreview==='draft'" :size="16" /><Play v-else :size="16" /> {{ activePreview === 'draft' ? '停止' : '试听' }}</button></div>
          <p v-if="renderingPreview" class="helper" role="status">正在合成试听语音…</p>
        </div>
      </section>
      <section class="panel editor-panel">
        <div class="section-header"><div class="section-icon"><History :size="19" /></div><div><h2>发布记录</h2><p>可恢复到已发布过的声音</p></div></div>
        <div class="editor-body">
          <p v-if="!studio.versions.length" class="helper">发布声音后，版本会出现在这里。</p>
          <div v-for="version in studio.versions" :key="version.id" class="comparison">
            <div><strong>V{{ version.id }} · {{ voiceLabel(version.voice.timbre) }}</strong><small>{{ formatDate(version.createdAt) }} · {{ pitchLabel(version.voice.pitch) }} · {{ speedLabel(version.voice.speed) }}</small></div>
            <span v-if="version.id === published.id" class="mini-tag">使用中</span>
            <button v-else class="button secondary" :disabled="!!working" @click="restore(version)">恢复</button>
          </div>
        </div>
      </section>
    </div>
  </div>
</template>
