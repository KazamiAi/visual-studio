export const voiceOptions = [
  { value: 'marin', text: '中文声线 01' },
  { value: 'coral', text: '中文声线 02' },
  { value: 'cedar', text: '中文声线 03' },
  { value: 'sage', text: '中文声线 04' },
  { value: 'mist', text: '中文声线 05' },
]
export const moods = [
  { id: 'auto', text: '跟随角色表情' },
  { id: 'neutral', text: '平静' },
  { id: 'smile', text: '轻快' },
  { id: 'surprise', text: '惊喜' },
]

export function voiceLabel(value) { return voiceOptions.find(item => item.value === value)?.text || value }
export function moodLabel(value) { return moods.find(mood => mood.id === value)?.text || moods[0].text }
export function pitchLabel(value) { return (value > 0 ? '+' : '') + value + ' st' }
export function speedLabel(value) {
  return value.toFixed(Math.abs(value * 10 - Math.round(value * 10)) < .001 ? 1 : 2) + '×'
}
