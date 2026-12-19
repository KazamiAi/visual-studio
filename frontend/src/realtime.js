import { api } from './api'

export async function connectRealtime({ microphone = false, onEvent, onDisconnect }) {
  const peer = new RTCPeerConnection()
  const events = peer.createDataChannel('oai-events')
  let stream
  let closed = false
  let disconnectedTimer
  let openTimeout
  const send = event => {
    if (events.readyState !== 'open') throw new Error('语音会话尚未连接。')
    events.send(JSON.stringify(event))
  }

  function close() {
    if (closed) return
    closed = true
    clearTimeout(disconnectedTimer)
    clearTimeout(openTimeout)
    stream?.getTracks().forEach(track => track.stop())
    events.close()
    peer.close()
  }
  peer.onconnectionstatechange = () => {
    if (closed) return
    clearTimeout(disconnectedTimer)
    if (peer.connectionState === 'failed') {
      close()
      onDisconnect?.()
    } else if (peer.connectionState === 'disconnected') {
      disconnectedTimer = setTimeout(() => { close(); onDisconnect?.() }, 3500)
    }
  }
  events.onmessage = message => {
    try { onEvent?.(JSON.parse(message.data)) }
    catch (error) { onEvent?.({ type: 'local.error', error: { message: error.message } }) }
  }

  try {
    if (microphone) {
      stream = await navigator.mediaDevices.getUserMedia({ audio: { echoCancellation: true, noiseSuppression: true } })
      stream.getTracks().forEach(track => peer.addTrack(track, stream))
    } else {
      peer.addTransceiver('audio', { direction: 'recvonly' })
    }
    const offer = await peer.createOffer()
    await peer.setLocalDescription(offer)
    const answer = await api('/realtime/session', {
      method: 'POST', body: { sdp: peer.localDescription.sdp },
      signal: AbortSignal.timeout(35000),
    })
    await peer.setRemoteDescription({ type: 'answer', sdp: answer })
    if (events.readyState !== 'open') {
      await new Promise((resolve, reject) => {
        events.addEventListener('open', resolve, { once: true })
        events.addEventListener('close', () => reject(new Error('语音连接已关闭。')), { once: true })
        openTimeout = setTimeout(() => reject(new Error('语音连接超时，请检查网络。')), 12000)
      })
    }
    clearTimeout(openTimeout)
    return { send, close, microphone }
  } catch (error) {
    close()
    throw error
  }
}

export function sendText(connection, text) {
  connection.send({ type: 'conversation.item.create', item: { type: 'message', role: 'user', content: [{ type: 'input_text', text }] } })
  connection.send({ type: 'response.create' })
}
