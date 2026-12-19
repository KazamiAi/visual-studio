import { assetUrl, upload } from './api'

export const sheet = '/portraits/guide.png'
export const expressions = [
  { id: 'neutral', label: '平静' },
  { id: 'smile', label: '微笑' },
  { id: 'surprise', label: '惊讶' },
]

export function portraitStyle(portrait, expression) {
  const id = portrait?.[expression] || portrait?.neutral
  return id ? { backgroundImage: 'url("' + assetUrl(id) + '")', backgroundSize: 'contain', backgroundPosition: 'center' }
    : { backgroundImage: 'url("' + sheet + '")', backgroundSize: '300% 100%',
      backgroundPosition: ({ neutral: '0%', smile: '50%', surprise: '100%' }[expression] || '0%') + ' center' }
}

async function loadImage(url) {
  const image = new Image()
  image.src = url
  await image.decode()
  return image
}

export async function demoPortrait(description, referenceId) {
  const source = await loadImage(referenceId ? assetUrl(referenceId) : sheet)
  const isReference = Boolean(referenceId)
  const requestedColor = Object.entries({ 粉: 320, 红: 345, 蓝: 211, 青: 183, 绿: 145, 紫: 271, 金: 42, 橙: 22 })
    .find(([key]) => description.includes(key))?.[1]
  const hue = requestedColor ?? [...description].reduce((sum, value) => (sum + value.charCodeAt(0)) % 360, 273)
  const result = { description, referenceId }
  for (const [index, expression] of expressions.entries()) {
    const canvas = document.createElement('canvas')
    canvas.width = 440
    canvas.height = 800
    const ctx = canvas.getContext('2d')
    const background = ctx.createRadialGradient(220, 305, 80, 220, 395, 550)
    background.addColorStop(0, 'hsl(' + hue + ' 44% 26%)')
    background.addColorStop(1, '#0b1120')
    ctx.fillStyle = background
    ctx.fillRect(0, 0, canvas.width, canvas.height)
    if (isReference) {
      const scale = Math.min(410 / source.width, 725 / source.height)
      const width = source.width * scale
      const height = source.height * scale
      ctx.drawImage(source, (440 - width) / 2, (800 - height) / 2, width, height)
      if (index) {
        ctx.fillStyle = index === 1 ? '#d8baff' : '#baf7ff'
        ctx.font = '52px sans-serif'
        ctx.fillText(index === 1 ? '✦' : '!', 350, 118)
      }
    } else {
      const width = source.width / 3
      ctx.filter = 'hue-rotate(' + (hue - 271) + 'deg)'
      ctx.drawImage(source, width * index, 0, width, source.height, 0, 0, 440, 800)
      ctx.filter = 'none'
    }
    const blob = await new Promise(resolve => canvas.toBlob(resolve, 'image/png'))
    if (!blob) throw new Error('无法生成本地立绘。')
    const uploaded = await upload('/assets/image', blob, expression.id + '.png')
    result[expression.id] = uploaded.id
  }
  return result
}
