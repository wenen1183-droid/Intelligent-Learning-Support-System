<script setup lang="ts">
import { nextTick, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  closeSession,
  createSession,
  listChatModels,
  pageSessions,
  sendMessage,
  sessionMessages
} from '@/api/chat'
import type { ChatMessage, ChatSession, LlmModelOption } from '@/types/api'
import { formatDateTime } from '@/utils/format'

/** 模型选择器中 0 = 系统默认路由（不传 modelId） */
const DEFAULT_MODEL = 0
const MODEL_KEY = 'smart_study_chat_model_id'

const sessions = ref<ChatSession[]>([])
const messages = ref<ChatMessage[]>([])
const activeId = ref<number | null>(null)
const content = ref('')
const sending = ref(false)
const messagesRef = ref<HTMLElement>()
const chatModels = ref<LlmModelOption[]>([])
const selectedModelId = ref<number>(DEFAULT_MODEL)

/** 加载可用的 CHAT 模型并恢复上次选择（V2.11 M6） */
const modelsLoading = ref(false)

async function loadModels() {
  modelsLoading.value = true
  try {
    const list = await listChatModels()
    chatModels.value = list || []
    const remembered = Number(localStorage.getItem(MODEL_KEY) || 0)
    const stillValid =
      remembered === DEFAULT_MODEL || chatModels.value.some((item) => item.id === remembered)
    selectedModelId.value = stillValid ? remembered : DEFAULT_MODEL
  } catch {
    chatModels.value = []
    selectedModelId.value = DEFAULT_MODEL
  } finally {
    modelsLoading.value = false
  }
}

function onModelChange(value: number) {
  selectedModelId.value = value
  localStorage.setItem(MODEL_KEY, String(value))
}

async function loadSessions() {
  const data = await pageSessions({ page: 1, size: 50 })
  sessions.value = data.list
  if (!activeId.value && sessions.value.length) {
    await selectSession(sessions.value[0].id)
  }
}

async function selectSession(id: number) {
  activeId.value = id
  const data = await sessionMessages(id, { page: 1, size: 100 })
  messages.value = data.list
  scrollToBottom()
}

function scrollToBottom() {
  nextTick(() => {
    if (messagesRef.value) {
      messagesRef.value.scrollTop = messagesRef.value.scrollHeight
    }
  })
}

async function createNew() {
  const { sessionId } = await createSession({ title: '新的答疑会话' })
  await loadSessions()
  await selectSession(sessionId)
}

async function send() {
  const text = content.value.trim()
  if (!text || !activeId.value) return
  sending.value = true
  try {
    const modelId = selectedModelId.value === DEFAULT_MODEL ? undefined : selectedModelId.value
    const reply = await sendMessage(activeId.value, text, modelId)
    content.value = ''
    await selectSession(activeId.value)
    if (reply.blocked) {
      ElMessage.warning('该提问涉及直接索要答案，已给出启发式引导')
    }
  } catch {
    // 发送失败：输入框内容保留（成功路径才清空），学生可换模型或稍后重发
  } finally {
    sending.value = false
  }
}

async function closeCurrent() {
  if (!activeId.value) return
  await ElMessageBox.confirm('确认关闭当前会话？', '提示', { type: 'warning' })
  await closeSession(activeId.value)
  ElMessage.success('会话已关闭')
  activeId.value = null
  messages.value = []
  await loadSessions()
}

onMounted(() => {
  loadSessions()
  loadModels()
})
</script>

<template>
  <div class="page">
    <h2 class="page-title">智能答疑</h2>

    <div class="chat-wrap">
      <div class="chat-sessions">
        <el-button type="primary" class="new-btn" @click="createNew">新建会话</el-button>
        <div
          v-for="item in sessions"
          :key="item.id"
          class="chat-session-item"
          :class="{ active: item.id === activeId }"
          @click="selectSession(item.id)"
        >
          <div class="session-title">{{ item.title || '未命名会话' }}</div>
          <div class="muted">{{ formatDateTime(item.lastMessageAt || item.createdAt) }}</div>
        </div>
        <el-empty v-if="!sessions.length" description="暂无会话" :image-size="60" />
      </div>

      <div class="chat-main">
        <div class="chat-messages" ref="messagesRef">
          <el-empty v-if="!activeId" description="请选择或新建会话" />
          <template v-else>
            <div
              v-for="message in messages"
              :key="message.id"
              class="chat-bubble"
              :class="message.role === 'USER' ? 'mine' : 'ai'"
            >
              <div>{{ message.content }}</div>
              <div v-if="message.blocked" class="blocked-tip">该问题已被安全策略拦截，仅提供解题思路引导</div>
            </div>
            <el-empty v-if="!messages.length" description="发一条消息开始答疑吧" :image-size="60" />
          </template>
        </div>

        <div class="chat-input">
          <el-input
            v-model="content"
            type="textarea"
            :rows="3"
            maxlength="2000"
            show-word-limit
            placeholder="请输入你的问题（请不要直接索要完整答案）"
            :disabled="!activeId"
            @keydown.ctrl.enter="send"
          />
          <div class="input-actions">
            <div class="input-actions-left">
              <label class="ai-model-label">选择 AI 模型</label>
              <el-select
                :model-value="selectedModelId"
                size="small"
                class="model-select"
                :disabled="sending || modelsLoading"
                :loading="modelsLoading"
                aria-label="选择 AI 模型"
                @update:model-value="onModelChange"
              >
                <el-option label="默认模型" :value="DEFAULT_MODEL" />
                <el-option v-for="item in chatModels" :key="item.id" :label="item.name" :value="item.id" :title="item.modelId" />
              </el-select>
              <el-button link type="danger" :disabled="!activeId" @click="closeCurrent">关闭会话</el-button>
            </div>
            <el-button type="primary" :loading="sending" :disabled="!activeId" @click="send">
              发送（Ctrl+Enter）
            </el-button>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.new-btn {
  width: 100%;
  margin-bottom: 8px;
}

.session-title {
  font-size: 14px;
  margin-bottom: 4px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.input-actions {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-top: 8px;
}

.input-actions-left {
  display: flex;
  align-items: center;
  gap: 10px;
}

/* 输入区左下角模型选择器（V2.11 M6）：醒目化——明确标签 + 主题色底 + 加粗当前模型 */
.ai-model-label {
  font-size: 13px;
  font-weight: 600;
  color: var(--el-color-primary);
  white-space: nowrap;
}

.model-select {
  width: 230px;
}

.model-select :deep(.el-select__wrapper) {
  background: var(--el-color-primary-light-9);
  border: 1px solid var(--el-color-primary-light-5);
  font-weight: 600;
}
</style>
