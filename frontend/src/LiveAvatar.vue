<script>
let runtime
function cubism() {
  if (!runtime) {
    const loadCore = window.Live2DCubismCore ? Promise.resolve() : new Promise((resolve, reject) => {
      const script = document.createElement('script')
      script.src = '/api/live2d/core.js?v=5.2'
      script.onload = resolve
      script.onerror = () => { script.remove(); reject(new Error('Cubism Core 未安装。')) }
      document.head.append(script)
    })
    runtime = loadCore.then(async () => {
      const pixi = await import('pixi.js')
      const { Live2DModel } = await import('pixi-live2d-display/cubism4')
      Live2DModel.registerTicker(pixi.Ticker)
      return { pixi, Live2DModel }
    }).catch(error => { runtime = undefined; throw error })
  }
  return runtime
}
</script>

<script setup>
import { onActivated, onDeactivated, onMounted, onUnmounted, ref, watch } from 'vue'
import { api } from './api'

const props = defineProps({
  modelId: String,
  expression: { type: String, default: 'neutral' },
  speaking: Boolean,
  mouth: { type: Number, default: null },
  name: { type: String, default: '角色' },
})
const emit = defineEmits(['ready'])
const host = ref(null)
const state = ref('loading')
let app
let model
let resize
let token = 0
let visible = true

const expressionParameters = {
  neutral: {},
  smile: { ParamMouthForm: 1, ParamEyeLSmile: .92, ParamEyeRSmile: .92, ParamEyeLOpen: .76, ParamEyeROpen: .76, ParamCheek: .35 },
  surprise: { ParamMouthForm: -.66, ParamEyeLOpen: 1.3, ParamEyeROpen: 1.3, ParamBrowLY: .87, ParamBrowRY: .87, ParamAngleX: -7 },
}

function cleanup() {
  resize?.disconnect()
  model?.destroy()
  app?.destroy(true, { children: true })
  app = model = resize = null
}

async function load() {
  const request = ++token
  state.value = 'loading'
  emit('ready', false)
  cleanup()
  try {
    const [engine, spec] = await Promise.all([cubism(), api('/live2d/' + (props.modelId || 'demo'))])
    if (request !== token) return
    const { pixi, Live2DModel } = engine
    if (!pixi.utils.isWebGLSupported()) throw new Error('WebGL unavailable')
    const avatar = await Live2DModel.from(new URL(spec.url, location.origin).href, {
      autoInteract: false, autoUpdate: false,
    })
    if (request !== token) { avatar.destroy(); return }
    model = avatar
    app = new pixi.Application({
      backgroundAlpha: 0, antialias: true, autoDensity: true,
      resolution: Math.min(devicePixelRatio, 1.5), width: 1, height: 1, autoStart: false,
    })
    host.value.append(app.view)
    app.stage.addChild(model)
    const { width, height } = model.getLocalBounds()
    model.anchor.set(.5, 0)
    const fit = () => {
      const { clientWidth: w, clientHeight: h } = host.value
      if (!w || !h || !width || !height) return
      app.renderer.resize(w, h)
      model.scale.set(Math.min(w * 1.20 / width, h * 1.90 / height))
      model.position.set(w / 2, h * .02)
    }
    resize = new ResizeObserver(fit)
    resize.observe(host.value)
    fit()

    const core = model.internalModel.coreModel
    const count = core.getParameterCount()
    const namedLips = model.internalModel.settings.getLipSyncParameters()
    const lipParameters = namedLips?.length ? namedLips : ['ParamMouthOpenY']
    const indices = new Map()
    const set = (name, value, weight) => {
      if (!indices.has(name)) indices.set(name, core.getParameterIndex(name))
      const index = indices.get(name)
      if (index >= 0 && index < count) core.setParameterValueByIndex(index, value, weight)
    }
    let elapsed = 0
    let lip = 0
    let weights = { neutral: 1, smile: 0, surprise: 0 }
    const reduced = matchMedia('(prefers-reduced-motion: reduce)').matches
    model.internalModel.on('beforeModelUpdate', () => {
      for (const key of Object.keys(weights)) {
        weights[key] += ((props.expression === key ? 1 : 0) - weights[key]) * (reduced ? 1 : .19)
        for (const [name, value] of Object.entries(expressionParameters[key])) set(name, value, weights[key])
      }
      if (!reduced) {
        set('ParamAngleZ', Math.sin(elapsed / 1700) * 2.9, .7)
        set('ParamBodyAngleX', Math.sin(elapsed / 2460) * 2, .55)
        set('ParamBreath', (1 + Math.sin(elapsed / 910)) / 2, .75)
      }
      const animatedLip = .16 + Math.max(0, Math.sin(elapsed / 73)) * .46
      const target = props.speaking ? (props.mouth ?? animatedLip) : weights.surprise * .42 + weights.smile * .10
      lip += (target - lip) * .44
      for (const parameter of lipParameters) set(parameter, lip, 1)
    })
    app.ticker.add(() => {
      elapsed += app.ticker.deltaMS
      model.update(app.ticker.deltaMS)
    })
    app.render()
    if (visible) app.start()
    state.value = 'ready'
    emit('ready', true)
  } catch (error) {
    if (request !== token) return
    console.warn('Live2D model loading failed', error)
    cleanup()
    state.value = 'failed'
  }
}

watch(() => props.modelId, load)
onMounted(load)
onActivated(() => { visible = true; app?.start() })
onDeactivated(() => { visible = false; app?.stop() })
onUnmounted(() => { token++; cleanup() })
</script>

<template>
  <div class="live-avatar" :data-avatar-status="state" role="img" :aria-label="name + ' Live2D 形象'">
    <div ref="host" class="live-avatar-canvas"></div>
    <p v-if="state !== 'ready'" class="helper" role="status">
      {{ state === 'loading' ? '正在载入 Live2D…' : 'Live2D 加载失败，请检查模型文件和浏览器 WebGL。' }}
    </p>
  </div>
</template>
