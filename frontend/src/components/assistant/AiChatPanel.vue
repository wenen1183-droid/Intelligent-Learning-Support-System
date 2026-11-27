<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import jellyfish from '@/assets/jellyfish.png'
import { ApiError } from '@/api/request'
import * as chatApi from '@/api/chat'
import type { AiSecurityCheckItem, ChatMessage, ChatSession, LlmModelOption } from '@/types/api'
import AiSecurityPanel from '@/components/ai/AiSecurityPanel.vue'
import { notifySecurityChecks, showSecurityErrorDialog } from '@/composables/useSecurityNotice'
import { useVoiceAssistant } from '@/composables/useVoiceAssistant'

/**
 * AI 助手聊天窗口（第二阶段：对接后端已有的 /api/v1/chat 接口）。
 * - 打开时优先恢复上次使用的会话，无可用会话则自动新建；
 * - 发送消息调用真实后端，发送后统一重拉消息列表，避免 USER 消息重复展示；
 * - 后端为 Mock 模式时，回复带 [DEMO-MODE] 标记，界面明确展示“演示模式”；
 * - V2.11 M6：输入区左下角模型选择器，只列启用中的 CHAT 模型；切换模型不换会话（上下文保留）；
 *   选择具体模型时后端直连该模型（失败如实报错不回退 Mock），发送失败恢复输入框内容。
 */

const emit = defineEmits<{ (e: 'close'): void }>()

const SESSION_KEY = 'smart_study_assistant_session_id'
const MODEL_KEY = 'smart_study_chat_model_id'
/** 模型选择器中 0 = 系统默认路由（不传 modelId） */
const DEFAULT_MODEL = 0
const PAGE_SIZE = 100
const DEMO_MARK = '[DEMO-MODE]'

// 快捷提问：点击后填入输入框，由学生补充具体内容再发送
const quickPrompts = [
  { key: 'homework', label: '作业答疑', fill: '这道作业题我卡在了……' },
  { key: 'wrong', label: '错题讲解', fill: '这道错题我总是做错，能帮我分析一下原因吗？' },
  { key: 'knowledge', label: '知识点讲解', fill: '这个知识点我不太理解：' },
  { key: 'advice', label: '学习建议', fill: '根据我的学情，能给我一些学习建议吗？' }
]

const sessions = ref<ChatSession[]>([])
const session = ref<ChatSession | null>(null)
const messages = ref<ChatMessage[]>([])
/** 当前会话最近一轮的真实安全检查记录（语音转写与键盘输入共用同一后端入口） */
const securityChecks = ref<AiSecurityCheckItem[]>([])
const input = ref('')
const sending = ref(false)
const loadingSessions = ref(false)
const loadingMessages = ref(false)
const errorText = ref('')
const blockedHint = ref('')
const pendingText = ref('')
const showHistory = ref(false)
const confirmClose = ref(false)
const inputRef = ref<{ focus: () => void } | null>(null)
const listRef = ref<HTMLElement | null>(null)

// V2.11 M6 模型选择器：只列启用中的 CHAT 场景模型（含 GENERAL），无密钥
const chatModels = ref<LlmModelOption[]>([])
const selectedModelId = ref<number>(DEFAULT_MODEL)

const canSend = computed(
  () =>
    !sending.value &&
    input.value.trim().length > 0 &&
    !(session.value && session.value.status !== 'ACTIVE')
)

const sessionActive = computed(() => !session.value || session.value.status === 'ACTIVE')
const sessionTitle = computed(() => session.value?.title || '新会话')
const demoMode = computed(() => messages.value.some((message) => isDemo(message.content)))

function isDemo(content: string): boolean {
  return (content || '').includes(DEMO_MARK)
}

function displayContent(content: string): string {
  return (content || '').replace(/\[DEMO-MODE\]\s*/g, '').trim()
}

function formatTime(value: string | null): string {
  if (!value) return '暂无消息'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return value
  return date.toLocaleString('zh-CN', {
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit'
  })
}

function describeError(error: unknown): string {
  if (error instanceof ApiError) {
    switch (error.code) {
      case 42901:
        return '提问太频繁了，请稍等 1 分钟再试。'
      case 50201:
        return 'AI 服务暂时不可用，请稍后重试。'
      case 50401:
        return 'AI 响应超时，请稍后重试。'
      case 40901:
        return '当前会话已结束，请新建会话后再提问。'
      case 401:
        return '登录状态已失效，请重新登录。'
      default:
        return error.message || '请求失败，请稍后重试。'
    }
  }
  return '网络异常，请确认后端服务已启动。'
}

function scrollToBottom() {
  nextTick(() => {
    if (listRef.value) {
      listRef.value.scrollTop = listRef.value.scrollHeight
    }
  })
}

function useQuickPrompt(fill: string) {
  input.value = fill
  nextTick(() => inputRef.value?.focus())
}

async function loadSessions() {
  loadingSessions.value = true
  try {
    const page = await chatApi.pageSessions({ page: 1, size: 20 })
    sessions.value = page.list || []
  } catch (error) {
    errorText.value = describeError(error)
  } finally {
    loadingSessions.value = false
  }
}

async function loadMessages() {
  const current = session.value
  if (!current) {
    messages.value = []
    return
  }
  loadingMessages.value = true
  try {
    const collected: ChatMessage[] = []
    let pageNo = 1
    // 分页拉全：接口按 id 升序返回，最多拉取 5 页，避免极端长会话拖慢渲染
    for (let i = 0; i < 5; i++) {
      const page = await chatApi.sessionMessages(current.id, { page: pageNo, size: PAGE_SIZE })
      const list = page.list || []
      collected.push(...list)
      if (collected.length >= (page.total || 0) || list.length < PAGE_SIZE) break
      pageNo += 1
    }
    if (session.value?.id === current.id) {
      messages.value = collected
    }
  } catch (error) {
    errorText.value = describeError(error)
  } finally {
    loadingMessages.value = false
    scrollToBottom()
  }
}

async function selectSession(target: ChatSession) {
  confirmClose.value = false
  showHistory.value = false
  blockedHint.value = ''
  errorText.value = ''
  session.value = target
  localStorage.setItem(SESSION_KEY, String(target.id))
  messages.value = []
  securityChecks.value = []
  await loadMessages()
  await loadSecurityChecks(target.id)
}

/** 会话检查记录：只展示后端已持久化的真实结果 */
async function loadSecurityChecks(sessionId: number) {
  try {
    const checks = await chatApi.sessionSecurityChecks(sessionId)
    securityChecks.value = checks || []
    notifySecurityChecks(securityChecks.value)
  } catch {
    securityChecks.value = []
  }
}

async function startNewSession() {
  confirmClose.value = false
  showHistory.value = false
  blockedHint.value = ''
  errorText.value = ''
  try {
    const created = await chatApi.createSession({})
    const fresh: ChatSession = {
      id: created.sessionId,
      title: null,
      relatedQuestionId: null,
      status: 'ACTIVE',
      lastMessageAt: null,
      createdAt: new Date().toISOString()
    }
    session.value = fresh
    sessions.value = [fresh, ...sessions.value.filter((item) => item.id !== fresh.id)]
    messages.value = []
    securityChecks.value = []
    localStorage.setItem(SESSION_KEY, String(fresh.id))
    scrollToBottom()
  } catch (error) {
    errorText.value = describeError(error)
  }
}

async function initSession() {
  await loadSessions()
  const savedId = Number(localStorage.getItem(SESSION_KEY) || 0)
  const activeSessions = sessions.value.filter((item) => item.status === 'ACTIVE')
  const restored = activeSessions.find((item) => item.id === savedId) || activeSessions[0]
  if (restored) {
    await selectSession(restored)
  } else {
    await startNewSession()
  }
}

async function send() {
  if (!canSend.value) return
  const text = input.value.trim()
  input.value = ''
  errorText.value = ''
  blockedHint.value = ''
  pendingText.value = text
  sending.value = true
  scrollToBottom()
  try {
    if (!session.value) {
      await startNewSession()
    }
    if (!session.value || session.value.status !== 'ACTIVE') {
      errorText.value = '当前会话已结束，请新建会话后再提问。'
      input.value = text
      return
    }
    const modelId = selectedModelId.value === DEFAULT_MODEL ? undefined : selectedModelId.value
    const reply = await chatApi.sendMessage(session.value.id, text, modelId)
    pendingText.value = ''
    securityChecks.value = reply.securityChecks || []
    // 同步请求已由后端确认检查结果，这里只做展示与一次性提示
    notifySecurityChecks(securityChecks.value)
    const current = sessions.value.find((item) => item.id === session.value?.id)
    if (current) {
      current.lastMessageAt = new Date().toISOString()
      if (!current.title) current.title = text.slice(0, 30)
    }
    if (session.value && !session.value.title) {
      session.value.title = text.slice(0, 30)
    }
    if (reply.blocked) {
      blockedHint.value = '该提问已触发答案保护，小水母改为引导式回复。'
    }
    // 后端只返回 USER 消息 id，这里统一重拉消息列表，保证 USER / ASSISTANT 两条都完整展示
    await loadMessages()
    if (autoSpeak.value && reply.reply && ttsSupported) {
      speakingMessageId.value = null
      voice.speak(reply.reply)
    }
  } catch (error) {
    pendingText.value = ''
    // 安全类错误由专用弹窗说明，不再重复显示文字横幅
    if (error instanceof ApiError && showSecurityErrorDialog(error, { onEditInput: () => { input.value = text } })) {
      errorText.value = ''
    } else {
      errorText.value = describeError(error)
    }
    // 发送失败时保留学生输入（未静默丢弃，也不静默换模型重发）；若学生已重新输入则不覆盖
    if (!input.value.trim()) {
      input.value = text
    }
    // 发送失败时回拉一次，确认学生提问是否已落库
    await loadMessages().catch(() => undefined)
  } finally {
    pendingText.value = ''
    sending.value = false
    scrollToBottom()
  }
}

async function doCloseSession() {
  if (!session.value) return
  const targetId = session.value.id
  try {
    await chatApi.closeSession(targetId)
    if (session.value?.id === targetId) {
      session.value = { ...session.value, status: 'CLOSED' }
    }
    const item = sessions.value.find((entry) => entry.id === targetId)
    if (item) item.status = 'CLOSED'
    confirmClose.value = false
    errorText.value = ''
    // 已结束的会话不再作为下次恢复目标
    localStorage.removeItem(SESSION_KEY)
  } catch (error) {
    confirmClose.value = false
    errorText.value = describeError(error)
  }
}

async function toggleHistory() {
  showHistory.value = !showHistory.value
  if (showHistory.value) {
    confirmClose.value = false
    await loadSessions()
  }
}

function onKeydown(event: KeyboardEvent) {
  if (event.ctrlKey && event.key === 'Enter') {
    event.preventDefault()
    send()
  }
}

/** 加载可用的 CHAT 模型并恢复上次选择（记忆的模型已停用/删除时回到默认） */
async function loadChatModels() {
  try {
    const list = await chatApi.listChatModels()
    chatModels.value = list || []
    const remembered = Number(localStorage.getItem(MODEL_KEY) || 0)
    const stillValid =
      remembered === DEFAULT_MODEL || chatModels.value.some((item) => item.id === remembered)
    selectedModelId.value = stillValid ? remembered : DEFAULT_MODEL
  } catch {
    // 模型列表加载失败不阻塞聊天：保持默认路由，学生仍可正常提问
    chatModels.value = []
    selectedModelId.value = DEFAULT_MODEL
  }
}

/** 切换模型：仅影响后续消息走哪个模型，会话与历史上下文保持不变 */
function onModelChange(value: number) {
  // el-select 为单向绑定（:model-value），必须在这里同步选中值，
  // 否则选择框文字不更新、发送时也一直用旧值（所选模型不生效）
  selectedModelId.value = value
  localStorage.setItem(MODEL_KEY, String(value))
}

// ====== V2.11 第四步：小水母语音交互（语音输入 / 回答朗读 / “小优小优”唤醒） ======
// 基于浏览器 Web Speech API，状态全部来自真实识别/合成事件，不伪造阶段；
// 语音文本沿用现有发送链路（会话权限、启发式答疑、限流、AI 审计、所选模型均不变）。
const autoSendAfterWake = ref(false) // 唤醒后语音指令是否自动发送（默认需用户确认）
const autoSpeak = ref(false) // AI 回复自动朗读开关
const speakingMessageId = ref<number | null>(null) // 当前正在朗读的消息 ID
const wakeOn = ref(false) // 语音唤醒开关（用户主动开启并授权麦克风后，当前页面前台监听）
/** 唤醒开关记忆：开启过一次后刷新/重开面板自动恢复，无需每次手动开启 */
const WAKE_KEY = 'smart_study_voice_wake_on'

const voice = useVoiceAssistant({
  wakeWord: '小优小优',
  onResult: (text, source) => {
    // 识别结果填入输入框，允许编辑后发送；唤醒来源按“自动发送”设置决定
    input.value = text
    if (source === 'wake' && autoSendAfterWake.value) {
      voice.stopDictation() // 自动发送时结束听写，避免把 AI 回答/朗读声再录进去
      void send()
      voice.resumeWake() // 结束听写后恢复「小优小优」唤醒监听（朗读回答时会再次暂停）
    }
  },
  onInterim: (text) => {
    // 连续听写：正在说的话实时回显到输入框，让用户确信还在聆听
    input.value = text
  },
  onSilenceSend: (text) => {
    // 唤醒后静默 3 秒：自动结束听写并直接发出识别到的问题（组合函数已停止听写并恢复唤醒监听）
    input.value = text
    void send()
  },
  onWake: () => {
    // 明确语音反馈后进入本次语音输入；唤醒词本身不会发送给模型
    ElMessage.success('小水母已唤醒，请说出你的问题')
    voice.speak('我在，请说', () => voice.startDictation('wake'))
  },
  onError: (message) => ElMessage.warning(message)
})
const { speechSupported, ttsSupported, state: voiceState, speaking: voiceSpeaking } = voice

// 权限被拒/无麦克风等硬错误会让组合函数内部复位（wakeArmed=false）；
// 同步回 UI 开关，避免“开关还亮着但实际已停止监听”的误导
watch(voice.wakeArmed, (armed) => {
  if (!armed && wakeOn.value) wakeOn.value = false
})

// 记忆唤醒偏好：随开关变化写入本地存储
watch(wakeOn, (value) => {
  localStorage.setItem(WAKE_KEY, value ? '1' : '0')
})

onMounted(() => {
  // 上次开启过唤醒则自动恢复：已授权时无感生效；被拒/不支持会经上面的 watch 复位开关
  if (localStorage.getItem(WAKE_KEY) === '1' && speechSupported) {
    wakeOn.value = true
    voice.enableWake()
  }
})

watch(voiceSpeaking, (val) => {
  if (!val) speakingMessageId.value = null
})

const dictating = computed(() => voiceState.value === 'listening' || voiceState.value === 'recognizing')

const voiceStateLabel = computed(() => {
  if (sending.value) return 'AI 正在回答'
  switch (voiceState.value) {
    case 'speaking':
      return '正在朗读'
    case 'listening':
      return '正在聆听'
    case 'recognizing':
      return '正在识别'
    case 'waitingWake':
      return '等待唤醒'
    default:
      return '已停止'
  }
})

function onWakeSwitch(value: string | number | boolean) {
  if (value) {
    voice.enableWake()
  } else {
    voice.disableWake()
  }
}

/** 手动朗读 / 停止朗读某条 AI 回答 */
function toggleRead(message: ChatMessage) {
  if (voiceSpeaking.value && speakingMessageId.value === message.id) {
    voice.stopSpeaking()
    speakingMessageId.value = null
  } else {
    speakingMessageId.value = message.id
    voice.speak(displayContent(message.content))
  }
}

/** 关闭面板前释放语音资源（录音、唤醒监听、朗读全部停止） */
function onPanelClose() {
  voice.stopAll()
  emit('close')
}

watch(() => messages.value.length, scrollToBottom)
watch(sending, scrollToBottom)

// 组件卸载（关闭面板 / 退出登录 / 离开系统）时停止录音、唤醒监听与朗读并释放资源
onBeforeUnmount(() => {
  voice.stopAll()
})

onMounted(() => {
  initSession()
  loadChatModels()
})
</script>

<template>
  <section class="assistant-panel" aria-label="AI 学习助手">
    <header class="assistant-header">
      <img :src="jellyfish" alt="小水母" class="assistant-avatar" />
      <div class="assistant-title">
        <div class="name">
          <span>小水母 · AI 学习助手</span>
          <span v-if="demoMode" class="demo-badge">演示模式</span>
        </div>
        <div class="desc">
          <span class="session-title">{{ sessionTitle }}</span>
          <span v-if="session && session.status !== 'ACTIVE'" class="closed-text"> · 已结束</span>
        </div>
      </div>
      <button class="assistant-history-toggle" type="button" @click="toggleHistory">历史</button>
      <button class="assistant-close" type="button" aria-label="关闭聊天窗口" @click="onPanelClose">
        <span class="close-icon">×</span>
      </button>
    </header>

    <div v-if="demoMode" class="demo-banner">
      当前为 Mock 演示模式，回复由后端模拟生成，不代表真实 AI 答疑
    </div>

    <div class="assistant-quick">
      <button
        v-for="item in quickPrompts"
        :key="item.key"
        type="button"
        class="quick-chip"
        @click="useQuickPrompt(item.fill)"
      >
        {{ item.label }}
      </button>
    </div>

    <div v-if="errorText" class="assistant-error">
      <span>{{ errorText }}</span>
      <button type="button" class="notice-close" aria-label="关闭提示" @click="errorText = ''">×</button>
    </div>

    <div v-if="blockedHint" class="assistant-blocked-hint">
      <span>{{ blockedHint }}</span>
      <button type="button" class="notice-close" aria-label="关闭提示" @click="blockedHint = ''">×</button>
    </div>

    <AiSecurityPanel
      v-if="securityChecks.length"
      :checks="securityChecks"
      item-unit="次"
      title="助手安全检查"
      class="assistant-security"
    />

    <div ref="listRef" class="assistant-messages">
      <div v-if="loadingMessages" class="messages-state">正在加载消息…</div>
      <template v-else>
        <div v-if="!messages.length" class="welcome-card">
          <img :src="jellyfish" alt="" class="welcome-avatar" />
          <div>
            <p class="welcome-line">你好呀，我是小水母，你的 AI 学习助手。</p>
            <p class="welcome-sub">
              遇到不会的题、不懂的知识点都可以问我。我会用提问和提示带你一步步想明白，而不是直接给答案。
            </p>
          </div>
        </div>

        <div
          v-for="message in messages"
          :key="message.id"
          class="assistant-row"
          :class="message.role === 'USER' ? 'user' : 'assistant'"
        >
          <template v-if="message.role === 'USER'">
            <div class="user-col">
              <div class="chat-bubble mine">{{ message.content }}</div>
              <span v-if="message.blocked" class="blocked-tag">已触发答案保护 · 改为引导式回复</span>
            </div>
          </template>
          <template v-else>
            <img :src="jellyfish" alt="" class="bubble-avatar" />
            <div class="ai-col">
              <span v-if="isDemo(message.content)" class="demo-tag">演示回复</span>
              <div class="chat-bubble ai">{{ displayContent(message.content) }}</div>
              <button
                v-if="ttsSupported"
                type="button"
                class="link-btn read-btn"
                @click="toggleRead(message)"
              >
                {{ voiceSpeaking && speakingMessageId === message.id ? '停止朗读' : '朗读' }}
              </button>
            </div>
          </template>
        </div>

        <div v-if="sending && pendingText" class="assistant-row user">
          <div class="user-col">
            <div class="chat-bubble mine pending">{{ pendingText }}</div>
          </div>
        </div>
        <div v-if="sending" class="assistant-row assistant">
          <img :src="jellyfish" alt="" class="bubble-avatar" />
          <div class="chat-bubble ai typing">
            <span class="dot" />
            <span class="dot" />
            <span class="dot" />
          </div>
        </div>
      </template>
    </div>

    <div class="assistant-input">
      <div v-if="session && session.status !== 'ACTIVE'" class="closed-hint">
        <span>当前会话已结束，无法继续提问</span>
        <button type="button" class="link-btn" @click="startNewSession">新建会话</button>
      </div>
      <el-input
        ref="inputRef"
        v-model="input"
        type="textarea"
        :rows="2"
        resize="none"
        maxlength="2000"
        show-word-limit
        :disabled="sending || (!!session && session.status !== 'ACTIVE')"
        placeholder="输入你的问题（Ctrl + Enter 发送）"
        @keydown="onKeydown"
      />
      <!-- 语音交互工具条（V2.11 第四步）：小水母语音输入 / 唤醒 / 朗读；不支持时明确提示，文字聊天不受影响 -->
      <div class="voice-bar">
        <template v-if="speechSupported">
          <el-button
            size="small"
            :type="dictating ? 'danger' : 'primary'"
            plain
            round
            :disabled="sending || (!!session && session.status !== 'ACTIVE')"
            @click="voice.toggleDictation()"
          >
            {{ dictating ? '停止录音' : '语音输入' }}
          </el-button>
          <span class="voice-item" title="开启后在本页面前台监听，说「小优小优」即可唤醒小水母">
            <el-switch v-model="wakeOn" size="small" @change="onWakeSwitch" />
            唤醒
          </span>
          <el-checkbox v-model="autoSendAfterWake" size="small">自动发送</el-checkbox>
        </template>
        <span v-else class="voice-unsupported">浏览器不支持语音识别</span>
        <span v-if="ttsSupported" class="voice-item">
          <el-switch v-model="autoSpeak" size="small" />
          朗读
        </span>
        <el-tag size="small" type="info" effect="plain">{{ voiceStateLabel }}</el-tag>
      </div>
      <div class="input-actions">
        <div class="input-actions-left">
          <label class="ai-model-label">选择 AI 模型</label>
          <el-select
            :model-value="selectedModelId"
            size="small"
            class="model-select"
            :disabled="sending"
            aria-label="选择 AI 模型"
            @update:model-value="onModelChange"
          >
            <el-option label="默认模型" :value="DEFAULT_MODEL" />
            <el-option v-for="item in chatModels" :key="item.id" :label="item.name" :value="item.id" :title="item.modelId" />
          </el-select>
          <span class="muted">请勿直接索要完整答案</span>
        </div>
        <el-button type="primary" size="small" :loading="sending" :disabled="!canSend" @click="send">
          发送
        </el-button>
      </div>
    </div>

    <div v-if="showHistory" class="assistant-history">
      <div class="history-head">
        <strong>历史会话</strong>
        <div class="history-head-actions">
          <button type="button" class="link-btn" @click="startNewSession">新建会话</button>
          <button type="button" class="link-btn" @click="showHistory = false">返回聊天</button>
        </div>
      </div>

      <div class="history-list">
        <div v-if="loadingSessions" class="history-empty">正在加载会话…</div>
        <div v-else-if="!sessions.length" class="history-empty">暂无历史会话</div>
        <button
          v-for="item in sessions"
          :key="item.id"
          type="button"
          class="history-item"
          :class="{ current: item.id === session?.id }"
          @click="selectSession(item)"
        >
          <div class="history-item-top">
            <span class="history-title">{{ item.title || '未命名会话' }}</span>
            <span class="history-status" :class="{ on: item.status === 'ACTIVE' }">
              {{ item.status === 'ACTIVE' ? '进行中' : '已结束' }}
            </span>
          </div>
          <div class="history-meta">{{ formatTime(item.lastMessageAt) }}</div>
        </button>
      </div>

      <footer class="history-foot">
        <template v-if="session && sessionActive">
          <template v-if="confirmClose">
            <span class="confirm-text">结束后无法继续提问</span>
            <button type="button" class="danger-btn" @click="doCloseSession">确认结束</button>
            <button type="button" class="link-btn" @click="confirmClose = false">取消</button>
          </template>
          <button v-else type="button" class="danger-btn" @click="confirmClose = true">
            结束当前会话
          </button>
        </template>
        <button v-else-if="session" type="button" class="link-btn" @click="startNewSession">
          新建会话
        </button>
      </footer>
    </div>
  </section>
</template>

<style scoped>
.assistant-panel {
  position: relative;
  display: flex;
  flex-direction: column;
  background: #fff;
  border-radius: 16px;
  box-shadow: 0 12px 40px rgba(64, 108, 180, 0.22);
  overflow: hidden;
  border: 1px solid #e4eefc;
}

.assistant-header {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 12px 14px;
  background: linear-gradient(135deg, #e8f3ff 0%, #f9fcff 100%);
  border-bottom: 1px solid #e9f1fb;
}

.assistant-avatar {
  width: 38px;
  height: 38px;
  border-radius: 50%;
  object-fit: cover;
  flex: none;
  box-shadow: 0 2px 8px rgba(64, 128, 220, 0.18);
}

.assistant-title {
  flex: 1;
  min-width: 0;
}

.assistant-title .name {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 15px;
  font-weight: 600;
  color: #1f2d3d;
  white-space: nowrap;
}

.assistant-title .desc {
  font-size: 12px;
  color: #7a8ba3;
  margin-top: 2px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.session-title {
  color: #5b8fd6;
}

.closed-text {
  color: #b0bac7;
}

.demo-badge {
  flex: none;
  padding: 1px 6px;
  border-radius: 8px;
  background: #fff1d6;
  border: 1px solid #f3cf8a;
  color: #a06b12;
  font-size: 11px;
  font-weight: 500;
}

.assistant-history-toggle {
  flex: none;
  border: 1px solid #cfe0f5;
  background: #f4f9ff;
  color: #3f7fd0;
  border-radius: 12px;
  padding: 3px 10px;
  font-size: 12px;
  cursor: pointer;
}

.assistant-history-toggle:hover {
  background: #e6f2ff;
}

.assistant-close {
  border: none;
  background: transparent;
  cursor: pointer;
  width: 28px;
  height: 28px;
  border-radius: 50%;
  color: #7a8ba3;
  font-size: 18px;
  line-height: 1;
  flex: none;
}

.assistant-close:hover {
  background: #eaf2fd;
  color: #409eff;
}

.demo-banner {
  padding: 6px 14px;
  background: #fff8e6;
  border-bottom: 1px solid #fbe6b4;
  color: #a06b12;
  font-size: 12px;
  line-height: 1.5;
}

.assistant-quick {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  padding: 10px 14px 6px;
}

.quick-chip {
  border: 1px solid #d7e8fb;
  background: #f4f9ff;
  color: #3f7fd0;
  border-radius: 14px;
  padding: 4px 10px;
  font-size: 12px;
  cursor: pointer;
  transition: all 0.15s ease;
}

.quick-chip:hover {
  background: #e6f2ff;
  border-color: #9fcdfa;
}

.assistant-error,
.assistant-blocked-hint {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  margin: 6px 14px 0;
  padding: 7px 10px;
  border-radius: 8px;
  font-size: 12.5px;
  line-height: 1.5;
}

.assistant-error {
  background: #fef0f0;
  border: 1px solid #fbc4c4;
  color: #c45656;
}

.assistant-blocked-hint {
  background: #fff8e6;
  border: 1px solid #fbe6b4;
  color: #a06b12;
}

.notice-close {
  margin-left: auto;
  border: none;
  background: transparent;
  cursor: pointer;
  color: inherit;
  font-size: 14px;
  line-height: 1;
  flex: none;
}

.assistant-messages {
  flex: 1;
  overflow-y: auto;
  padding: 8px 14px 12px;
}

.messages-state {
  padding: 18px 0;
  text-align: center;
  color: #8fa3bc;
  font-size: 13px;
}

.welcome-card {
  display: flex;
  gap: 10px;
  padding: 12px;
  margin-bottom: 10px;
  border-radius: 12px;
  background: #f6faff;
  border: 1px solid #e4eefc;
}

.welcome-avatar {
  width: 34px;
  height: 34px;
  border-radius: 50%;
  object-fit: cover;
  flex: none;
}

.welcome-line {
  margin: 0 0 4px;
  font-size: 13.5px;
  color: #2b3c50;
  font-weight: 600;
}

.welcome-sub {
  margin: 0;
  font-size: 12.5px;
  color: #7a8ba3;
  line-height: 1.6;
}

.assistant-row {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  margin-bottom: 10px;
}

.assistant-row.user {
  justify-content: flex-end;
}

.user-col {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 4px;
  max-width: 80%;
}

.ai-col {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 4px;
  max-width: 80%;
}

.bubble-avatar {
  width: 26px;
  height: 26px;
  border-radius: 50%;
  object-fit: cover;
  flex: none;
  margin-top: 2px;
}

.assistant-messages :deep(.chat-bubble) {
  max-width: 100%;
  border-radius: 10px;
  font-size: 13.5px;
  margin-bottom: 0;
}

.blocked-tag {
  padding: 1px 6px;
  border-radius: 8px;
  background: #fff1d6;
  border: 1px solid #f3cf8a;
  color: #a06b12;
  font-size: 11px;
}

.demo-tag {
  padding: 1px 6px;
  border-radius: 8px;
  background: #fff1d6;
  border: 1px solid #f3cf8a;
  color: #a06b12;
  font-size: 11px;
}

.typing {
  display: flex;
  gap: 4px;
  align-items: center;
  padding: 12px 14px !important;
}

.typing .dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #9db4d0;
  animation: typing-bounce 1.2s infinite ease-in-out;
}

.typing .dot:nth-child(2) {
  animation-delay: 0.15s;
}

.typing .dot:nth-child(3) {
  animation-delay: 0.3s;
}

@keyframes typing-bounce {
  0%,
  60%,
  100% {
    transform: translateY(0);
    opacity: 0.5;
  }
  30% {
    transform: translateY(-4px);
    opacity: 1;
  }
}

.assistant-input {
  border-top: 1px solid #eef3fa;
  padding: 10px 12px 12px;
  background: #fbfdff;
}

.closed-hint {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 8px;
  padding: 6px 10px;
  border-radius: 8px;
  background: #f4f6f9;
  color: #7a8ba3;
  font-size: 12.5px;
}

.input-actions {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: 8px;
}

.input-actions-left {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}

/* 输入区左下角模型选择器（V2.11 M6）：与提示文案同行，窄面板下不挤压发送按钮 */
/* AI 模型选择器醒目化：明确标签 + 主题色底 + 加粗当前模型 */
.ai-model-label {
  font-size: 12px;
  font-weight: 600;
  color: var(--el-color-primary);
  white-space: nowrap;
  flex: none;
}

/* 语音交互工具条（V2.11 第四步） */
.voice-bar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 8px;
}

.voice-item {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 12px;
  color: var(--el-text-color-regular);
  white-space: nowrap;
}

.voice-unsupported {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.read-btn {
  margin-top: 4px;
  font-size: 12px;
  padding: 0;
}

.model-select {
  width: 190px;
  flex: none;
}

.model-select :deep(.el-select__wrapper) {
  background: var(--el-color-primary-light-9);
  border: 1px solid var(--el-color-primary-light-5);
  font-weight: 600;
}

.model-select :deep(.el-select__wrapper) {
  min-height: 26px;
  font-size: 12px;
}

.input-actions .muted {
  font-size: 12px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.assistant-history {
  position: absolute;
  inset: 0;
  z-index: 20;
  display: flex;
  flex-direction: column;
  background: #fff;
}

.history-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 12px 14px;
  border-bottom: 1px solid #e9f1fb;
  background: #f7fbff;
  font-size: 14px;
  color: #1f2d3d;
}

.history-head-actions {
  display: flex;
  gap: 8px;
}

.history-list {
  flex: 1;
  overflow-y: auto;
  padding: 8px 10px;
}

.history-empty {
  padding: 24px 0;
  text-align: center;
  color: #8fa3bc;
  font-size: 13px;
}

.history-item {
  display: block;
  width: 100%;
  text-align: left;
  border: 1px solid #edf2f9;
  background: #fff;
  border-radius: 10px;
  padding: 9px 11px;
  margin-bottom: 8px;
  cursor: pointer;
}

.history-item:hover {
  background: #f6faff;
}

.history-item.current {
  border-color: #9fcdfa;
  background: #f0f7ff;
}

.history-item-top {
  display: flex;
  align-items: center;
  gap: 8px;
}

.history-title {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: 13px;
  color: #2b3c50;
}

.history-status {
  flex: none;
  padding: 1px 6px;
  border-radius: 8px;
  background: #f2f4f7;
  color: #8a97a8;
  font-size: 11px;
}

.history-status.on {
  background: #e8f6ee;
  color: #3f9c65;
}

.history-meta {
  margin-top: 4px;
  font-size: 11.5px;
  color: #96a5b8;
}

.history-foot {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 10px 14px;
  border-top: 1px solid #eef3fa;
  background: #fbfdff;
}

.confirm-text {
  flex: 1;
  font-size: 12.5px;
  color: #a06b12;
}

.danger-btn {
  border: 1px solid #f3c2c2;
  background: #fff3f3;
  color: #c45656;
  border-radius: 12px;
  padding: 4px 10px;
  font-size: 12px;
  cursor: pointer;
}

.danger-btn:hover {
  background: #ffe9e9;
}

.link-btn {
  border: none;
  background: transparent;
  color: #3f7fd0;
  font-size: 12.5px;
  cursor: pointer;
  padding: 2px 4px;
}

.link-btn:hover {
  text-decoration: underline;
}
</style>
