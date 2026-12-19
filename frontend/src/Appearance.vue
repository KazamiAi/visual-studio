<script setup>
import { computed, onActivated, onMounted, ref } from 'vue'
import { Aperture, Check, ChevronDown, CircleUserRound, Images, LibraryBig, LoaderCircle, Radio, Save, Sparkles, Upload, X } from 'lucide-vue-next'
import { api, assetUrl, send, upload } from './api'
import { demoPortrait, expressions } from './portraits'
import LiveAvatar from './LiveAvatar.vue'

const props = defineProps({
  studio: { type: Object, required: true },
  designId: Number,
  newDesign: Boolean,
})
const emit = defineEmits(['saved', 'reload', 'notify', 'back'])
const noPortrait = { description: '', referenceId: null, neutral: null, smile: null, surprise: null }
const profile = ref(props.newDesign ? { name: '', title: '', greeting: '', lore: '' } : { ...props.studio.character })
const description = ref(props.newDesign ? '' : props.studio.portrait.description)
const referenceId = ref(props.newDesign ? null : props.studio.portrait.referenceId)
const referenceName = ref(referenceId.value ? '已保存参考图' : '')
const generated = ref(props.newDesign ? { ...noPortrait } : { ...props.studio.portrait })
const fingerprint = computed(() => JSON.stringify([description.value.trim(), referenceId.value]))
const generatedFor = ref(fingerprint.value)
const modelId = ref(props.newDesign ? 'demo' : props.studio.portrait.live2dId || 'demo')
const modelName = ref('')
const modelReady = ref(false)
const modelInput = ref(null)
const id = ref(props.designId)
const revision = ref(0)
const completed = ref(false)
const voices = ref([])
const voiceId = ref(null)
const voiceLoadError = ref('')
const voicesLoading = ref(true)
const loading = ref(!!props.designId)
const loadError = ref('')
const expression = ref('neutral')
const uploadInput = ref(null)
const phase = ref('')
const error = ref('')
const hasImages = computed(() => expressions.every(item => generated.value[item.id]))
const currentImages = computed(() => generatedFor.value === fingerprint.value && hasImages.value)
const canComplete = computed(() => modelReady.value &&
  [profile.value.name, profile.value.title, profile.value.greeting, profile.value.lore].every(value => value.trim()))

onActivated(loadVoices)
onMounted(() => {
  if (props.designId) loadDesign()
  else loadModelName()
})

async function loadModelName() {
  const current = modelId.value
  modelName.value = ''
  if (current === 'demo') return
  try {
    const saved = await api('/live2d/' + current)
    if (modelId.value === current) modelName.value = saved.filename
  } catch { /* LiveAvatar reports model loading errors. */ }
}

async function loadVoices() {
  voiceLoadError.value = ''
  voicesLoading.value = true
  try { voices.value = await api('/library/voices') }
  catch (cause) { voiceLoadError.value = cause.message }
  finally { voicesLoading.value = false }
}

function adopt(design) {
  id.value = design.id
  revision.value = design.revision
  completed.value = design.completed
  voiceId.value = design.voiceId ?? null
  profile.value = { ...design.character }
  description.value = design.portrait.description
  referenceId.value = design.portrait.referenceId
  referenceName.value = referenceId.value ? '已保存参考图' : ''
  generated.value = { ...design.portrait }
  generatedFor.value = fingerprint.value
  const nextModel = design.portrait.live2dId || 'demo'
  if (modelId.value !== nextModel) {
    modelReady.value = false
    modelId.value = nextModel
  }
  loadModelName()
}

async function loadDesign() {
  loading.value = true
  loadError.value = ''
  try { adopt(await api('/library/' + props.designId)) }
  catch (cause) { loadError.value = cause.message }
  finally { loading.value = false }
}

function clearReference() { referenceId.value = null; referenceName.value = '' }

async function importModel(event) {
  const file = event.target.files?.[0]
  event.target.value = ''
  if (!file) return
  phase.value = '导入中'
  error.value = ''
  try {
    if (file.size > 32 * 1024 * 1024) throw new Error('Live2D ZIP 请控制在 32 MB 内。')
    const model = await upload('/live2d', file)
    modelReady.value = false
    modelId.value = model.id
    modelName.value = model.filename
  } catch (cause) { error.value = cause.message }
  finally { phase.value = '' }
}

function showDemo() {
  if (modelId.value === 'demo') return
  modelReady.value = false
  modelId.value = 'demo'
  modelName.value = ''
  error.value = ''
}

async function reference(event) {
  const file = event.target.files?.[0]
  event.target.value = ''
  if (!file) return
  error.value = ''
  phase.value = '上传参考图'
  try {
    referenceId.value = (await upload('/assets/image', file)).id
    referenceName.value = file.name
  } catch (cause) { error.value = cause.message }
  finally { phase.value = '' }
}

async function generate() {
  phase.value = '生成中'
  error.value = ''
  const details = description.value.trim() || '根据上传的参考图设计角色'
  const referenceIdAtStart = referenceId.value
  try {
    const portrait = props.studio.mode === 'openai'
      ? await send('/portraits/generate', { description: details, referenceId: referenceIdAtStart })
      : await demoPortrait(details, referenceIdAtStart)
    if (!description.value.trim()) description.value = details
    generated.value = portrait
    generatedFor.value = JSON.stringify([details, referenceIdAtStart])
    emit('notify', '概念图已生成。')
  } catch (cause) { error.value = cause.message }
  finally { phase.value = '' }
}

async function save(complete, apply = false) {
  const existing = id.value
  const portrait = {
    ...(currentImages.value ? generated.value : noPortrait),
    description: description.value.trim(),
    referenceId: referenceId.value,
    live2dId: modelId.value,
  }
  phase.value = apply ? '应用中' : '保存中'
  error.value = ''
  try {
    const design = await send(existing ? '/library/' + existing : '/library', {
      character: profile.value, portrait, completed: complete,
      starterPortrait: modelId.value === 'demo', revision: revision.value, voiceId: voiceId.value,
    }, existing ? 'PUT' : 'POST')
    adopt(design)
    if (apply) {
      await send('/library/' + design.id + '/apply', { revision: design.revision })
      emit('reload')
    }
    emit('notify', apply ? '「' + design.character.name + '」已应用到展台。' : complete ? '设计已完成并存入角色库。' : '草稿已保存到角色库。')
  } catch (cause) {
    error.value = cause.message
    if (!existing && id.value) emit('notify', '角色已保存。' + cause.message)
  } finally {
    phase.value = ''
    if (!existing && id.value) emit('saved', id.value)
  }
}
</script>

<template>
  <div class="page-head">
    <div><p class="context-label"><Images :size="15" /> 角色工作台</p>
      <h1>形象设计</h1><p class="page-sub">{{ profile.name || '未命名角色' }} · {{ completed ? '已完成的设计' : '编辑中的设计' }}</p></div>
    <button class="button secondary" @click="emit('back')"><LibraryBig :size="17" /> 返回资源库</button>
  </div>
  <div v-if="loading || loadError" class="panel boot-panel">
    <LoaderCircle v-if="loading" :size="22" class="spin" />
    {{ loadError || '正在读取角色设计…' }}
    <button v-if="loadError" class="button secondary" @click="loadDesign">重试</button>
  </div>
  <div v-else class="editor-grid">
    <div class="editor-stack">
      <section class="panel editor-panel">
        <div class="section-header"><div class="section-icon"><Aperture :size="19" /></div><div><h2>Live2D 模型</h2><p>{{ modelId === 'demo' ? 'Haru · Live2D Inc. 官方示例' : modelName || '已导入模型' }}</p></div></div>
        <div class="editor-body">
          <button class="upload-box" type="button" :disabled="!!phase" @click="modelInput.click()"><Upload :size="21" />
            <span>{{ phase === '导入中' ? phase : '导入 Live2D 模型' }}<strong>ZIP · Cubism 5.2 或更早 · 最大 32 MB</strong></span>
          </button>
          <input ref="modelInput" class="sr-only" type="file" aria-label="Live2D 模型 ZIP" accept=".zip,application/zip" @change="importModel" />
          <button v-if="modelId !== 'demo'" type="button" class="button secondary" :disabled="!!phase" @click="showDemo">使用官方示例</button>
        </div>
      </section>

      <details class="panel editor-panel concept-panel">
        <summary class="section-header"><div class="section-icon"><Sparkles :size="19" /></div><div><h2>形象参考</h2><p>保存描述、参考图和概念图</p></div><ChevronDown :size="17" /></summary>
        <form class="editor-body" @submit.prevent="generate">
          <label>形象描述<textarea v-model="description" :disabled="!!phase" maxlength="600" rows="4" placeholder="例如银白短发、紫色瞳孔、深色制服和青色徽章"></textarea></label>
          <div v-if="referenceId" class="reference-preview">
            <img :src="assetUrl(referenceId)" alt="当前参考图" /><span>{{ referenceName }}</span>
            <button class="icon-button" type="button" aria-label="移除参考图" :disabled="!!phase" @click="clearReference"><X :size="18" /></button>
          </div>
          <button v-else class="upload-box" type="button" :disabled="!!phase" @click="uploadInput.click()">
            <Upload :size="21" /><span>上传参考图<strong>PNG 或 JPEG，最大 10 MB</strong></span>
          </button>
          <input ref="uploadInput" class="sr-only" type="file" accept="image/png,image/jpeg" @change="reference" />
          <p class="helper">概念图可用于后续建模。展台的动态形象由导入的 Cubism 模型驱动。</p>
          <img v-if="currentImages" class="concept-image" :src="assetUrl(generated.neutral)" alt="角色概念图" />
          <button class="button primary prominent" :disabled="!!phase || (!description.trim() && !referenceId)">
            <LoaderCircle v-if="phase === '生成中'" class="spin" :size="17" /><Sparkles v-else :size="17" /> {{ phase === '生成中' ? phase : '生成概念图' }}
          </button>
        </form>
      </details>

      <section class="panel editor-panel">
        <div class="section-header"><div class="section-icon"><CircleUserRound :size="19" /></div><div><h2>角色设定</h2><p>回复依据和界面显示信息</p></div></div>
        <div class="editor-body">
          <div class="form-row"><label>角色名<input v-model="profile.name" maxlength="32" :disabled="!!phase" /></label>
            <label>身份<input v-model="profile.title" maxlength="48" :disabled="!!phase" /></label></div>
          <label>开场白<input v-model="profile.greeting" maxlength="180" :disabled="!!phase" /></label>
          <label>角色背景与展品资料<textarea v-model="profile.lore" maxlength="2400" rows="4" :disabled="!!phase"></textarea></label>
          <label>角色声线
            <div class="select-control">
              <select v-model="voiceId" aria-label="角色声线" :disabled="!!phase || voicesLoading || !!voiceLoadError">
                <option :value="null">沿用当前展台声音</option>
                <option v-if="voiceId !== null && !voices.some(voice => voice.id === voiceId)" :value="voiceId">已绑定的声线</option>
                <option v-for="voice in voices" :key="voice.id" :value="voice.id">{{ voice.name }} · {{ voice.voice.speed.toFixed(2) }}×</option>
              </select><ChevronDown :size="17" />
            </div>
          </label>
          <p v-if="voicesLoading" class="helper">正在读取声音库…</p>
          <div v-else-if="voiceLoadError" class="voice-selection-hint">
            <p class="error-line" role="alert">{{ voiceLoadError }}</p>
            <button class="button secondary" type="button" @click="loadVoices">重新读取声线</button>
          </div>
          <p v-else-if="!voices.length" class="helper">在声音调试中把声线存入库后，即可在这里选择。</p>
          <p v-else class="helper">应用此角色时，所选声线会随模型和设定一起切换。</p>
        </div>
      </section>
    </div>

    <section class="panel preview-panel">
      <div class="section-header"><div class="section-icon"><Aperture :size="19" /></div><div><h2>Live2D 预览</h2>
        <p>平静、微笑和惊讶</p></div></div>
      <div class="portrait-preview live-preview">
        <LiveAvatar :model-id="modelId" :expression="expression" :name="profile.name || '未命名角色'" @ready="modelReady = $event" />
      </div>
      <div class="preview-footer design-actions">
        <div class="segmented" aria-label="表情预览">
          <button v-for="item in expressions" :key="item.id" :aria-pressed="expression === item.id" :class="{ selected: expression === item.id }" @click="expression=item.id">{{ item.label }}</button>
        </div>
        <p v-if="error" role="alert" class="error-line">{{ error }}</p>
        <p v-else-if="!canComplete" class="helper">模型载入并补齐角色设定后即可完成设计。</p>
        <div class="action-row">
          <button class="button secondary" :disabled="!!phase" @click="save(false)"><Save :size="17" /> 保存草稿</button>
          <button class="button secondary" :disabled="!!phase || !canComplete" @click="save(true)"><Check :size="17" /> 完成设计</button>
          <button class="button primary" :disabled="!!phase || !canComplete" @click="save(true, true)"><Radio :size="17" /> 应用到展台</button>
        </div>
      </div>
    </section>
  </div>
</template>
