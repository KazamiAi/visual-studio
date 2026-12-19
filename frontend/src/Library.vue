<script setup>
import { computed, onMounted, ref } from 'vue'
import { AudioLines, BookOpen, Images, LibraryBig, LoaderCircle, Pencil, Plus, Radio, RotateCw } from 'lucide-vue-next'
import { api, assetUrl, send } from './api'
import { portraitStyle } from './portraits'
import { moodLabel, pitchLabel, speedLabel, voiceLabel } from './voices'

const props = defineProps({
  studio: { type: Object, required: true },
  section: { type: String, required: true },
})
const emit = defineEmits(['edit', 'create', 'applied', 'section', 'edit-voice', 'voice-applied'])
const library = ref({ designs: [], appliedDesign: null, voices: [] })
const isVoices = computed(() => props.section === 'voices')
const voiceById = computed(() => new Map(library.value.voices.map(voice => [voice.id, voice])))
const filter = ref('all')
const loading = ref(true)
const applying = ref(null)
const applyingVoice = ref(null)
const busy = computed(() => applying.value !== null || applyingVoice.value !== null)
const error = ref('')
const tabs = computed(() => {
  const complete = library.value.designs.filter(item => item.completed).length
  return [
    { id: 'all', label: '全部', count: library.value.designs.length },
    { id: 'draft', label: '草稿', count: library.value.designs.length - complete },
    { id: 'complete', label: '已完成', count: complete },
  ]
})
const visible = computed(() => library.value.designs.filter(item =>
  filter.value === 'all' || item.completed === (filter.value === 'complete')))
const dateFormat = new Intl.DateTimeFormat('zh-CN', { dateStyle: 'medium', timeStyle: 'short' })

onMounted(load)

async function load() {
  loading.value = true
  error.value = ''
  try { library.value = await api('/library') }
  catch (cause) { error.value = cause.message }
  finally { loading.value = false }
}

function selectionStatus(item) {
  const active = library.value.appliedDesign
  if (active?.id !== item.id) return ''
  if (item.revision !== active.revision) return '展台使用旧版'
  const bound = voiceById.value.get(item.voiceId)
  if (bound && JSON.stringify(bound.voice) !== JSON.stringify(props.studio.publishedVoice.voice)) {
    return '展台声线已变更'
  }
  return '展台在用'
}

function cover(item) {
  if (item.portrait.neutral || item.starterPortrait) return portraitStyle(item.portrait, 'neutral')
  if (item.portrait.referenceId) return {
    backgroundImage: 'url("' + assetUrl(item.portrait.referenceId) + '")',
    backgroundSize: 'cover', backgroundPosition: 'center',
  }
  return null
}

async function apply(item) {
  applying.value = item.id
  error.value = ''
  try {
    library.value.appliedDesign = await send('/library/' + item.id + '/apply', { revision: item.revision })
    emit('applied', item.character.name)
  } catch (cause) { error.value = cause.message }
  finally { applying.value = null }
}

async function applyVoice(voice) {
  applyingVoice.value = voice.id
  error.value = ''
  try {
    await send('/library/voices/' + voice.id + '/apply')
    emit('voice-applied', voice.name)
  } catch (cause) { error.value = cause.message }
  finally { applyingVoice.value = null }
}
</script>

<template>
  <div class="page-head">
    <div><p class="context-label"><LibraryBig :size="15" /> 角色工作台</p>
      <h1>资源库</h1><p class="page-sub">{{ isVoices ? '复用已保存的声线，或将它们直接应用到展台。' : '继续编辑角色草稿，或将已完成的角色应用到展台。' }}</p></div>
    <button v-if="isVoices" class="button primary" @click="emit('edit-voice')"><AudioLines :size="17" /> 新建声线</button>
    <button v-else class="button primary" @click="emit('create')"><Plus :size="17" /> 新建角色</button>
  </div>

  <div class="segmented resource-tabs" aria-label="资源类型">
    <button :class="{ selected: !isVoices }" :aria-pressed="!isVoices" :disabled="busy" @click="emit('section', 'characters')">角色库</button>
    <button :class="{ selected: isVoices }" :aria-pressed="isVoices" :disabled="busy" @click="emit('section', 'voices')">声音库</button>
  </div>

  <section v-if="!isVoices" class="library-content" aria-label="角色设计列表">
    <div class="library-toolbar">
      <div class="segmented" aria-label="筛选角色状态">
        <button v-for="tab in tabs" :key="tab.id" :class="{ selected: filter === tab.id }"
          :aria-pressed="filter === tab.id" @click="filter = tab.id">
          {{ tab.label }} <span class="library-count">{{ tab.count }}</span>
        </button>
      </div>
      <button class="icon-button" aria-label="刷新角色库" title="刷新角色库" :disabled="loading || applying !== null" @click="load">
        <RotateCw :size="16" :class="{ spin: loading }" />
      </button>
    </div>
    <p v-if="error" class="error-line" role="alert">{{ error }}</p>
    <div v-if="loading && !library.designs.length" class="panel boot-panel"><LoaderCircle :size="22" class="spin" /> 正在读取角色…</div>
    <div v-else-if="!visible.length && !error" class="panel library-empty">
      <BookOpen :size="25" /><p>{{ filter === 'all' ? '还没有角色设计。' : filter === 'draft' ? '暂时没有草稿。' : '暂时没有完成的角色。' }}</p>
    </div>
    <div v-else class="library-grid">
      <article v-for="item in visible" :key="item.id" class="panel library-card">
        <div class="library-cover">
          <div v-if="cover(item)" class="library-art" :style="cover(item)" aria-hidden="true"></div>
          <div v-else class="library-placeholder"><Images :size="29" /><span>{{ item.portrait.live2dId ? 'Live2D 模型' : '角色形象' }}</span></div>
          <div class="library-chips">
            <span class="library-status" :class="{ ready: item.completed }">{{ item.completed ? '已完成' : '草稿' }}</span>
            <span v-if="selectionStatus(item)" class="library-status current"><Radio :size="13" /> {{ selectionStatus(item) }}</span>
          </div>
        </div>
        <div class="library-card-body">
          <div><h2>{{ item.character.name || '未命名角色' }}</h2>
            <p class="library-role">{{ item.character.title || '暂未填写角色身份' }}</p></div>
          <p class="library-description">{{ item.portrait.description || item.character.greeting || '还没有填写形象描述。' }}</p>
          <p v-if="voiceById.has(item.voiceId)" class="library-link"><AudioLines :size="15" /> {{ voiceById.get(item.voiceId).name }}</p>
          <div class="library-card-footer">
            <time :datetime="item.updatedAt">{{ dateFormat.format(new Date(item.updatedAt)) }}</time>
            <div class="action-row">
              <button class="button secondary" :disabled="applying !== null" @click="emit('edit', item.id)">
                <Pencil :size="15" /> {{ item.completed ? '编辑设计' : '继续设计' }}
              </button>
              <button v-if="item.completed" class="button primary"
                :disabled="applying !== null || selectionStatus(item) === '展台在用'" @click="apply(item)">
                <LoaderCircle v-if="applying === item.id" :size="15" class="spin" /><Radio v-else :size="15" /> 应用到展台
              </button>
            </div>
          </div>
        </div>
      </article>
    </div>
  </section>

  <section v-else class="library-content" aria-label="声音列表">
    <div class="library-toolbar">
      <p class="helper">{{ library.voices.length }} 条声线</p>
      <button class="icon-button" aria-label="刷新声音库" title="刷新声音库" :disabled="loading || busy" @click="load">
        <RotateCw :size="16" :class="{ spin: loading }" />
      </button>
    </div>
    <p v-if="error" class="error-line" role="alert">{{ error }}</p>
    <div v-if="loading && !library.voices.length" class="panel boot-panel"><LoaderCircle :size="22" class="spin" /> 正在读取声线…</div>
    <div v-else-if="!library.voices.length && !error" class="panel library-empty">
      <AudioLines :size="25" /><p>还没有保存的声线，可在声音调试中添加。</p>
    </div>
    <div v-else class="library-grid">
      <article v-for="entry in library.voices" :key="entry.id" class="panel library-card">
        <div class="library-card-body">
          <div class="voice-card-heading">
            <div class="section-icon"><AudioLines :size="19" /></div>
            <div><h2>{{ entry.name }}</h2><p class="library-role">{{ voiceLabel(entry.voice.timbre) }} · {{ pitchLabel(entry.voice.pitch) }} · {{ speedLabel(entry.voice.speed) }}</p></div>
          </div>
          <p class="library-description">{{ moodLabel(entry.voice.emotion) }} · 情感强度 {{ entry.voice.emotionIntensity.toFixed(2) }}</p>
          <p v-if="entry.voice.sampleId" class="library-link">已保存参考样音</p>
          <div class="library-card-footer">
            <time :datetime="entry.createdAt">{{ dateFormat.format(new Date(entry.createdAt)) }}</time>
            <div class="action-row">
              <button class="button secondary" :disabled="busy" @click="emit('edit-voice', entry.id)"><Pencil :size="15" /> 打开调试</button>
              <button class="button primary" :disabled="busy" @click="applyVoice(entry)">
                <LoaderCircle v-if="applyingVoice === entry.id" :size="15" class="spin" /><Radio v-else :size="15" /> 应用声音
              </button>
            </div>
          </div>
        </div>
      </article>
    </div>
  </section>
</template>
