<script setup>
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { AudioLines, Aperture, CircleAlert, Images, LibraryBig, Radio, RotateCw, Shapes } from 'lucide-vue-next'
import { api } from './api'
import Exhibit from './Exhibit.vue'
import Appearance from './Appearance.vue'
import VoiceStudio from './VoiceStudio.vue'
import Library from './Library.vue'

const pages = [
  { id: 'exhibit', text: '展台对话', icon: Radio },
  { id: 'library', text: '资源库', icon: LibraryBig },
  { id: 'design', text: '设计', icon: Shapes },
]
const route = ref(readRoute())
const studio = ref(null)
const notice = ref('')
const loadError = ref('')
const lastEditor = {}
let noticeTimer
const mode = computed(() => studio.value?.mode === 'openai' ? 'GPT 云端' : '本地演示')
const designId = computed(() => route.value.editor === 'new' ? undefined
  : route.value.editor ?? studio.value?.appliedDesign?.id)

function readRoute() {
  const [view, section, target] = location.hash.slice(1).split('/')
  if (view === 'library') return { page: view, section: section === 'voices' ? 'voices' : 'characters' }
  if (view === 'design' || view === 'appearance' || view === 'voice') {
    const tab = view === 'voice' || (view === 'design' && section === 'voice') ? 'voice' : 'appearance'
    const raw = view === 'design' ? target : section
    const editor = tab === 'appearance' && raw === 'new' ? 'new'
      : /^[1-9]\d*$/.test(raw ?? '') && Number.isSafeInteger(Number(raw)) ? Number(raw) : undefined
    return { page: 'design', section: tab, editor }
  }
  return { page: 'exhibit' }
}

function select(id, section, editor) {
  const fragment = '#' + [id, section, editor].filter(value => value != null).join('/')
  if (location.hash !== fragment) location.hash = fragment
  route.value = readRoute()
}

watch(route, current => {
  if (current.page === 'design') lastEditor[current.section] = current.editor
  else {
    delete lastEditor.appearance
    delete lastEditor.voice
  }
}, { immediate: true, flush: 'sync' })

function openEditor(section) {
  if (route.value.section !== section) select('design', section, lastEditor[section])
}

function savedDesign(id) {
  history.replaceState(history.state, '', '#design/appearance/' + id)
  route.value = readRoute()
}

function updateRoute() { route.value = readRoute() }

function notify(message) {
  notice.value = message
  clearTimeout(noticeTimer)
  noticeTimer = setTimeout(() => { notice.value = '' }, 4200)
}

async function reload() {
  try {
    studio.value = await api('/studio')
    loadError.value = ''
    return true
  } catch (error) {
    loadError.value = error.message
    return false
  }
}

async function openApplied(name) {
  if (!(await reload())) {
    notify('已应用「' + name + '」，请刷新展台后查看。')
    return
  }
  select('exhibit')
  notify('「' + name + '」已应用到展台。')
}

onMounted(() => {
  window.addEventListener('hashchange', updateRoute)
  reload()
})
onUnmounted(() => {
  window.removeEventListener('hashchange', updateRoute)
  clearTimeout(noticeTimer)
})
</script>

<template>
  <div class="layout">
    <header class="app-bar">
      <div class="brand"><div class="brand-icon"><Aperture :size="23" :stroke-width="2.1" /></div>
        <div><strong>星港现场</strong><span>STARPORT STUDIO</span></div>
      </div>
      <nav aria-label="工作台视图">
        <button v-for="item in pages" :key="item.id" type="button" :class="{ active: item.id === route.page }"
          :aria-current="item.id === route.page ? 'page' : undefined" @click="select(item.id)">
          <component :is="item.icon" :size="18" /> {{ item.text }}
        </button>
      </nav>
      <div class="mode-chip" v-if="studio">
        <span class="mode-indicator" :class="{ online: mode === 'GPT 云端' }"></span>{{ mode }}
      </div>
    </header>
    <main v-if="studio" class="content">
      <Exhibit v-if="route.page === 'exhibit'" :studio="studio" @notify="notify" />
      <Library v-else-if="route.page === 'library'" :studio="studio" :section="route.section"
        @section="section => select('library', section === 'voices' ? 'voices' : undefined)"
        @create="select('design', 'appearance', 'new')" @edit="id => select('design', 'appearance', id)" @applied="openApplied"
        @edit-voice="id => select('design', 'voice', id)" @voice-applied="openApplied" />
      <template v-else>
        <div class="design-tabs segmented" aria-label="设计工具">
          <button type="button" :class="{ selected: route.section === 'appearance' }" :aria-pressed="route.section === 'appearance'"
            @click="openEditor('appearance')"><Images :size="17" /> 形象设计</button>
          <button type="button" :class="{ selected: route.section === 'voice' }" :aria-pressed="route.section === 'voice'"
            @click="openEditor('voice')"><AudioLines :size="17" /> 声音调试</button>
        </div>
        <KeepAlive :max="2">
          <Appearance v-if="route.section === 'appearance'" :key="'appearance-' + (designId ?? route.editor ?? 'studio')" :studio="studio"
            :design-id="designId" :new-design="route.editor === 'new'" @saved="savedDesign" @back="select('library')"
            @reload="reload" @notify="notify" />
          <VoiceStudio v-else :key="'voice-' + (route.editor ?? 'studio')" :studio="studio" :voice-id="route.editor"
            @reload="reload" @notify="notify" @open-library="select('library', 'voices')" />
        </KeepAlive>
      </template>
    </main>
    <main v-else class="content">
      <div class="panel boot-panel">
        <CircleAlert v-if="loadError" :size="24" />
        <Aperture v-else class="spin" :size="24" />
        {{ loadError || '正在连接星港工作台…' }}
        <button v-if="loadError" class="button secondary" @click="reload"><RotateCw :size="16" /> 重试</button>
      </div>
    </main>
    <div v-if="notice" role="status" class="toast">{{ notice }}<button aria-label="关闭提示" @click="notice=''">×</button></div>
  </div>
</template>
