/**
 * AI 学习助手语音交互组合式函数（V2.11 第四步）
 *
 * 实现方式：浏览器原生 Web Speech API，不依赖任何外部付费语音服务、密钥不落前端：
 * - 语音识别 SpeechRecognition（Chrome/Edge 可用；识别由浏览器厂商内置服务处理，需联网）
 * - 语音合成 speechSynthesis（本机系统声音，离线可用）
 * - 唤醒词「小优小优」：仅在本页面前台、用户主动开启并授权麦克风后监听；
 *   浏览器关闭/切后台后不再监听，也不承诺系统级后台唤醒。
 *
 * 诚实性约束：所有状态来自真实事件（识别回调、合成回调），不用定时器伪造阶段。
 */
import { ref, shallowRef } from 'vue'

/** 剥除 Markdown 符号与代码块，朗读纯文本 */
export function stripMarkdown(text: string): string {
  return text
    .replace(/```[\s\S]*?```/g, '，代码示例已省略，')
    .replace(/`([^`]+)`/g, '$1')
    .replace(/!\[[^\]]*\]\([^)]*\)/g, '')
    .replace(/\[([^\]]+)\]\([^)]*\)/g, '$1')
    .replace(/^#{1,6}\s*/gm, '')
    .replace(/[*_~]{1,3}([^*_~\n]+)[*_~]{1,3}/g, '$1')
    .replace(/^\s*[-*+]\s+/gm, '')
    .replace(/^\s*>\s?/gm, '')
    .replace(/\|/g, ' ')
    .replace(/\s{2,}/g, ' ')
    .trim()
}

/** 最小类型声明（仅用到的事件与属性） */
interface SpeechRecognitionResultLike {
  isFinal: boolean
  0: { transcript: string }
}
interface SpeechRecognitionEventLike {
  resultIndex: number
  results: { length: number; [index: number]: SpeechRecognitionResultLike }
}
interface SpeechRecognitionErrorEventLike {
  error: string
}
interface SpeechRecognitionLike {
  lang: string
  continuous: boolean
  interimResults: boolean
  maxAlternatives: number
  start(): void
  stop(): void
  abort(): void
  onresult: ((ev: SpeechRecognitionEventLike) => void) | null
  onerror: ((ev: SpeechRecognitionErrorEventLike) => void) | null
  onend: (() => void) | null
  onstart: (() => void) | null
}
type RecognitionCtor = new () => SpeechRecognitionLike

export type VoiceState =
  | 'off' // 未启用任何语音功能
  | 'idle' // 已停止
  | 'waitingWake' // 等待唤醒
  | 'listening' // 正在聆听
  | 'recognizing' // 正在识别
  | 'speaking' // 正在朗读

export interface VoiceAssistantOptions {
  /** 唤醒词（如「小优小优」），仅作为触发词，本身不会发送给模型 */
  wakeWord: string
  /** 一段语音指令识别完成（真实识别结果），来源 manual=麦克风按钮 / wake=唤醒后 */
  onResult: (text: string, source: 'manual' | 'wake') => void
  /** 临时识别结果实时回显（可选）：连续听写时每帧把“已确认+正在说”的预览文本给页面 */
  onInterim?: (text: string) => void
  /** 唤醒后静默 3 秒自动停止听写并发出问题（可选）：由页面执行发送；未提供时静默仅停止听写 */
  onSilenceSend?: (text: string, source: 'manual' | 'wake') => void
  /** 识别到唤醒词（由页面给出明确反馈并决定后续动作） */
  onWake: () => void
  /** 语音能力异常（权限拒绝、无设备、网络异常、不支持等），页面负责提示且保证文字聊天可用 */
  onError: (message: string) => void
}

function getRecognitionCtor(): RecognitionCtor | null {
  const w = window as unknown as { SpeechRecognition?: RecognitionCtor; webkitSpeechRecognition?: RecognitionCtor }
  return w.SpeechRecognition || w.webkitSpeechRecognition || null
}

export function useVoiceAssistant(options: VoiceAssistantOptions) {
  const Ctor = getRecognitionCtor()
  const speechSupported = !!Ctor
  const ttsSupported = typeof window !== 'undefined' && 'speechSynthesis' in window

  const state = ref<VoiceState>('idle')
  const speaking = ref(false)
  const wakeArmed = ref(false) // 语音唤醒开关（用户主动开启）
  let wakeLoopActive = false
  let wakeRec: SpeechRecognitionLike | null = null
  let dictRec: SpeechRecognitionLike | null = null
  let dictSource: 'manual' | 'wake' = 'manual'
  let wakeRestartTimer: number | undefined

  // ---------- 单实例工具 ----------
  function newRecognition(continuous: boolean, interim: boolean): SpeechRecognitionLike | null {
    if (!Ctor) return null
    const rec = new Ctor()
    rec.lang = 'zh-CN'
    rec.continuous = continuous
    rec.interimResults = interim
    rec.maxAlternatives = 1
    return rec
  }

  function transcriptOf(ev: SpeechRecognitionEventLike): string {
    let text = ''
    for (let i = ev.resultIndex; i < ev.results.length; i++) {
      text += ev.results[i][0].transcript
    }
    return text.trim()
  }

  function errorMessage(code: string): string {
    switch (code) {
      case 'not-allowed':
      case 'service-not-allowed':
        return '麦克风权限被拒绝，请在浏览器地址栏允许麦克风后重试；文字聊天不受影响'
      case 'audio-capture':
        return '未检测到可用麦克风设备，请检查设备连接；文字聊天不受影响'
      case 'network':
        return '语音识别服务网络异常（浏览器内置识别需联网），请稍后重试'
      case 'no-speech':
        return '没有听到声音，请靠近麦克风再试一次'
      case 'language-not-supported':
        return '当前浏览器不支持中文语音识别'
      default:
        return '语音识别异常，请稍后重试'
    }
  }

  // ---------- 麦克风按钮：连续听写（continuous + 静默自动续听，直到用户主动停止） ----------
  let dictFinalText = '' // 本轮听写已确认的累计文本（跨识别器重启保留）
  let dictRestartTimer: number | undefined

  // 唤醒场景静默 3 秒自动停止并发送（用户 2026-11-05 要求）：从开始聆听/最后一次听到声音起倒计时
  const WAKE_SILENCE_MS = 3000
  let dictSilenceTimer: number | undefined

  function scheduleWakeSilence() {
    if (dictSource !== 'wake') return
    if (dictSilenceTimer) window.clearTimeout(dictSilenceTimer)
    dictSilenceTimer = window.setTimeout(() => {
      dictSilenceTimer = undefined
      const text = dictFinalText
      stopDictation()
      state.value = wakeLoopActive ? 'waitingWake' : 'idle'
      // 有识别内容才触发发送；唤醒后一直没说话则直接回到等待唤醒
      if (text.trim()) options.onSilenceSend?.(text, 'wake')
      resumeWake()
    }, WAKE_SILENCE_MS)
  }

  function clearWakeSilence() {
    if (dictSilenceTimer) {
      window.clearTimeout(dictSilenceTimer)
      dictSilenceTimer = undefined
    }
  }

  function runDictation() {
    const rec = newRecognition(true, true)
    if (!rec) return
    dictRec = rec
    state.value = 'listening'
    rec.onresult = (ev) => {
      scheduleWakeSilence() // 听到声音即重置静默倒计时
      let interim = ''
      let hadFinal = false
      for (let i = ev.resultIndex; i < ev.results.length; i++) {
        const result = ev.results[i]
        const text = result[0].transcript
        if (result.isFinal) {
          const confirmed = text.trim()
          if (confirmed) {
            dictFinalText = dictFinalText ? dictFinalText + confirmed : confirmed
            hadFinal = true
          }
        } else {
          interim += text
        }
      }
      // 临时结果实时回显（确认句 + 正在说的内容），让用户确信“还在听”
      if (interim) options.onInterim?.((dictFinalText + interim).trim())
      // 每段话确认后回调一次累计全文，页面据此填入输入框/自动发送
      if (hadFinal) options.onResult(dictFinalText, dictSource)
    }
    rec.onerror = (ev) => {
      if (ev.error === 'not-allowed' || ev.error === 'service-not-allowed' || ev.error === 'audio-capture') {
        // 权限类硬错误：停止听写并提示，不自动重启
        options.onError(errorMessage(ev.error))
        dictRec = null
        state.value = wakeLoopActive ? 'waitingWake' : 'idle'
        return
      }
      // no-speech 是浏览器因静默结束的正常表现，由 onend 自动续听，不算异常
      if (ev.error !== 'aborted' && ev.error !== 'no-speech') options.onError(errorMessage(ev.error))
    }
    rec.onend = () => {
      if (dictRec !== rec) return // 用户已主动停止
      // 浏览器静默自动结束会话：无缝重启继续同一轮听写，已识别文本保留
      dictRec = null
      dictRestartTimer = window.setTimeout(() => {
        dictRestartTimer = undefined
        if (!dictRec) runDictation()
      }, 250)
    }
    try {
      rec.start()
    } catch {
      dictRec = null
      state.value = 'idle'
    }
  }

  function startDictation(source: 'manual' | 'wake') {
    if (!speechSupported) {
      options.onError('当前浏览器不支持语音识别，语音输入不可用；可继续使用文字聊天')
      return
    }
    stopDictation() // 防止多个录音实例并存
    dictFinalText = ''
    dictSource = source
    runDictation()
    if (source === 'wake') scheduleWakeSilence() // 3 秒内未开口也自动结束，回到等待唤醒
  }

  function stopDictation() {
    clearWakeSilence()
    if (dictRestartTimer) {
      window.clearTimeout(dictRestartTimer)
      dictRestartTimer = undefined
    }
    if (dictRec) {
      const rec = dictRec
      dictRec = null
      rec.onresult = null
      rec.onerror = null
      rec.onend = null
      try {
        rec.stop()
      } catch {
        // 已停止则忽略
      }
    }
  }

  /** 听写结束后，若唤醒开关仍开启则恢复唤醒监听（保持单识别器占用麦克风） */
  function resumeWake() {
    if (wakeLoopActive && !dictRec && !speaking.value) runWakeLoop()
  }

  /** 麦克风按钮点击：开始/停止录音 */
  function toggleDictation() {
    // 续听间隙（dictRestartTimer 待触发）也算“正在听”，点停止应结束而不是重开
    if (dictRec || dictRestartTimer !== undefined) {
      stopDictation()
      state.value = wakeLoopActive ? 'waitingWake' : 'idle'
      // 唤醒开关开着时，手动停止听写后恢复「小优小优」监听
      resumeWake()
    } else {
      startDictation('manual')
    }
  }

  // ---------- 语音唤醒「小优小优」 ----------
  function runWakeLoop() {
    if (!wakeLoopActive || speaking.value) return
    // 防重入：清理待重启定时器；已有唤醒监听或听写活跃时不再启动（保证单识别器占用麦克风）
    if (wakeRestartTimer) {
      window.clearTimeout(wakeRestartTimer)
      wakeRestartTimer = undefined
    }
    if (wakeRec || dictRec) return
    const rec = newRecognition(true, false)
    if (!rec) return
    wakeRec = rec
    rec.onresult = (ev) => {
      const text = transcriptOf(ev)
      if (text.includes(options.wakeWord)) {
        // 防重复唤醒：先停掉当前监听实例
        stopWakeListening()
        state.value = 'idle'
        options.onWake()
      }
    }
    rec.onerror = (ev) => {
      if (ev.error === 'not-allowed' || ev.error === 'service-not-allowed' || ev.error === 'audio-capture') {
        // 权限被拒/无设备：停止唤醒并提示，开关复位
        wakeArmed.value = false
        wakeLoopActive = false
        state.value = 'idle'
        options.onError(errorMessage(ev.error))
      }
      // no-speech / network 等瞬态错误由 onend 自动重启继续等待，不伪造状态
    }
    rec.onend = () => {
      wakeRec = null
      if (wakeLoopActive && !speaking.value) {
        if (state.value === 'waitingWake' || state.value === 'listening') {
          wakeRestartTimer = window.setTimeout(runWakeLoop, 400)
        }
      }
    }
    try {
      rec.start()
      if (state.value !== 'listening') state.value = 'waitingWake'
    } catch {
      wakeRec = null
    }
  }

  function stopWakeListening() {
    if (wakeRestartTimer) {
      window.clearTimeout(wakeRestartTimer)
      wakeRestartTimer = undefined
    }
    if (wakeRec) {
      const rec = wakeRec
      wakeRec = null
      rec.onresult = null
      rec.onerror = null
      rec.onend = null
      try {
        rec.stop()
      } catch {
        // 已停止则忽略
      }
    }
  }

  function enableWake() {
    if (!speechSupported) {
      options.onError('当前浏览器不支持语音识别，语音唤醒不可用；可点击麦克风按钮使用其他能力，或继续文字聊天')
      return
    }
    wakeArmed.value = true
    wakeLoopActive = true
    state.value = 'waitingWake'
    runWakeLoop()
  }

  function disableWake() {
    wakeArmed.value = false
    wakeLoopActive = false
    stopWakeListening()
    if (!dictRec && !speaking.value) state.value = 'idle'
  }

  // ---------- AI 回答朗读（语音合成，本机声音） ----------
  function pickChineseVoice(): SpeechSynthesisVoice | null {
    const voices = window.speechSynthesis.getVoices()
    return voices.find((v) => v.lang.toLowerCase().startsWith('zh')) || null
  }

  function stopSpeaking() {
    if (ttsSupported) window.speechSynthesis.cancel()
    speaking.value = false
    if (state.value === 'speaking') state.value = wakeLoopActive ? 'waitingWake' : 'idle'
    // 朗读结束后恢复唤醒监听
    if (wakeLoopActive) runWakeLoop()
  }

  function speak(text: string, onEnd?: () => void) {
    if (!ttsSupported) {
      options.onError('当前浏览器不支持语音朗读')
      return
    }
    const clean = stripMarkdown(text)
    if (!clean) return
    // 朗读期间暂停唤醒监听，避免扬声器声音触发自身录音
    stopWakeListening()
    stopDictation()
    window.speechSynthesis.cancel()
    const utter = new SpeechSynthesisUtterance(clean)
    utter.lang = 'zh-CN'
    utter.rate = 1
    const voice = pickChineseVoice()
    if (voice) utter.voice = voice
    // 修复：先执行 onEnd（如唤醒后进入听写），再决定是否恢复唤醒监听；
    // 若直接恢复唤醒会与 onEnd 启动的听写器同时占用麦克风，听写收不到声音（说话无文字、不报错）
    utter.onend = () => {
      speaking.value = false
      if (state.value === 'speaking') state.value = wakeLoopActive ? 'waitingWake' : 'idle'
      onEnd?.()
      if (wakeLoopActive && !dictRec) runWakeLoop()
    }
    utter.onerror = () => {
      speaking.value = false
      if (state.value === 'speaking') state.value = wakeLoopActive ? 'waitingWake' : 'idle'
      onEnd?.()
      if (wakeLoopActive && !dictRec) runWakeLoop()
    }
    speaking.value = true
    state.value = 'speaking'
    window.speechSynthesis.speak(utter)
  }

  // ---------- 统一释放 ----------
  function stopAll() {
    disableWake()
    stopDictation()
    if (ttsSupported) window.speechSynthesis.cancel()
    speaking.value = false
    state.value = 'idle'
  }

  return {
    speechSupported,
    ttsSupported,
    state,
    speaking,
    wakeArmed,
    startDictation,
    stopDictation,
    toggleDictation,
    resumeWake,
    enableWake,
    disableWake,
    speak,
    stopSpeaking,
    stopAll,
    stripMarkdown
  }
}
