<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Cpu } from '@element-plus/icons-vue'
import {
  createAiGenerateTask,
  createQuestion,
  deleteQuestion,
  generateVariants,
  getAiGenerateTask,
  getQuestion,
  latestAiGenerateTask,
  listVariants,
  pageQuestions,
  retryAiGenerateItem,
  reviewVariant,
  saveAiQuestions,
  updateQuestion
} from '@/api/questions'
import { knowledgeTree } from '@/api/knowledge'
import { llmModelOptions } from '@/api/llmModels'
import type {
  AiGenerateTaskView,
  AiQuestionDraft,
  AiSecurityCheckItem,
  KnowledgeNode,
  LlmModelOption,
  QuestionDetail,
  QuestionForm,
  QuestionItem
} from '@/types/api'
import { difficultyOptions, questionTypeOptions, subjects, visibilityOptions } from '@/utils/constants'
import { flattenKnowledge } from '@/utils/knowledge'
import { difficultyLabel, formatDateTime, labelOf, questionTypeLabel, reviewStatusLabels } from '@/utils/format'
import AiTaskPanel from '@/components/ai/AiTaskPanel.vue'
import AiSecurityPanel from '@/components/ai/AiSecurityPanel.vue'
import type { AiTaskCardView, AiTaskStatusType } from '@/components/ai/aiTaskTypes'
import { notifySecurityChecks, showSecurityErrorDialog } from '@/composables/useSecurityNotice'
import { ApiError } from '@/api/request'

const loading = ref(false)
const list = ref<QuestionItem[]>([])
const total = ref(0)
const tree = ref<KnowledgeNode[]>([])
const query = reactive({
  page: 1,
  size: 10,
  subject: '',
  type: '',
  difficulty: null as number | null,
  keyword: '',
  reviewStatus: ''
})

const knowledgeOptions = computed(() => flattenKnowledge(tree.value))

const dialogVisible = ref(false)
const formRef = ref()
const saving = ref(false)
const editingId = ref<number | null>(null)
const form = reactive<QuestionForm>({
  subject: '',
  questionType: 'SINGLE_CHOICE',
  stem: '',
  options: [],
  answer: '',
  difficulty: 3,
  knowledgeIds: [],
  visibility: 'PUBLIC'
})

const isChoice = computed(() =>
  ['SINGLE_CHOICE', 'MULTIPLE_CHOICE'].includes(form.questionType)
)

const variantVisible = ref(false)
const variantTarget = ref<QuestionItem | null>(null)
const variants = ref<QuestionDetail[]>([])
const variantWarnings = ref<string[]>([])
const variantLoading = ref(false)
const variantForm = reactive({ count: 3, min: 1, max: 5 })

// ====== V2.11 M4：可视化 AI 出题 ======
// 三步流程保持不变：① 母题与参数 → ② AI 生成（任务进度面板）→ ③ 预览编辑与保存。
// 进度如实反映后端能力：/questions/ai-generate/preview 为一次性同步返回（无逐题实时进度、无服务端任务），
// 因此只展示「请求已提交 / 等待模型返回 / 返回完成」等真实状态，不伪造逐题百分比或分阶段耗时。
const aiVisible = ref(false)
const aiStep = ref(1)
const aiGenerating = ref(false)
const aiFailed = ref(false)
const aiErrorMsg = ref('')
const aiSaving = ref(false)
const aiDrafts = ref<AiQuestionDraft[]>([])
const aiWarnings = ref<string[]>([])
const aiDemoMode = ref(false)
const aiElapsed = ref(0) // 完成后真实耗时（毫秒）
const aiElapsedSec = ref(0) // 等待中实时秒数（客户端计时，真实）
const aiModels = ref<LlmModelOption[]>([])
const aiSourceMode = ref<'bank' | 'manual'>('bank')
const aiSourceQuestionId = ref<number | null>(null)
const aiManual = reactive({ subject: '', questionType: 'SINGLE_CHOICE', stem: '', answer: '' })
const aiForm = reactive({
  count: 3,
  min: 1,
  max: 5,
  modelId: null as number | null,
  knowledgeIds: [] as number[]
})

// 生成任务面板状态（题目数量与逐题状态均来自后端真实任务）
type AiGenItemStatus = 'PENDING' | 'RUNNING' | 'DONE' | 'FAILED'
interface AiGenItem {
  itemId: number
  seq: number
  status: AiGenItemStatus
  /** 失败原因（后端任务项原文） */
  error?: string
  questionType?: string
  /** 生成结果（DONE 时来自任务项，未入库） */
  draft?: AiQuestionDraft
  elapsedMs?: number
}
const aiTaskId = ref<number | null>(null)
const aiTaskCount = ref(0)
const aiTaskTitle = ref('')
const aiTaskSubtitle = ref('')
const aiGenItems = ref<AiGenItem[]>([])
const aiTaskStartedAt = ref(0)
/** 后端真实安全检查记录（数据/指令/模型调用/结果校验） */
const aiSecurityChecks = ref<AiSecurityCheckItem[]>([])
// 任务摘要（学科/题型/数量/难度/模型）：取自本次真实参数，用于面板如实展示
const aiMetaSubject = ref('')
const aiMetaType = ref('')
const aiMetaDifficulty = ref('')
const aiMetaModel = ref('')
let aiWaitingTimer: ReturnType<typeof setInterval> | null = null
let aiPollTimer: ReturnType<typeof setInterval> | null = null

const aiCheckedCount = computed(() => aiDrafts.value.filter((d) => d.checked).length)
const aiDoneCount = computed(() => aiGenItems.value.filter((i) => i.status === 'DONE').length)
const aiFailedCount = computed(() => aiGenItems.value.filter((i) => i.status === 'FAILED').length)
const aiRunningItem = computed(() => aiGenItems.value.find((i) => i.status === 'RUNNING') || null)
/** 校验类提示（来自任务 warnings，逐题失败已在卡片中展示，避免重复） */
const aiOtherWarnings = computed(() => aiWarnings.value.filter((w) => !/^第\s*\d+\s*题生成失败/.test(w)))

const aiSummaryStatusText = computed(() => {
  if (aiGenerating.value) {
    const running = aiRunningItem.value
    if (running) return `AI 正在出题（第 ${running.seq} 题）`
    // 逐题都已出结果但任务尚未收尾 → 如实显示“结果整理中”
    if (aiDoneCount.value + aiFailedCount.value >= aiTaskCount.value) return '结果整理中'
    return 'AI 正在准备下一题'
  }
  if (aiFailed.value) return '生成失败'
  return aiDoneCount.value ? '已完成' : '未生成有效题目'
})
const aiSummaryStatusType = computed<AiTaskStatusType>(() => {
  if (aiGenerating.value) return 'warning'
  if (aiFailed.value) return 'danger'
  return aiDoneCount.value ? 'success' : 'warning'
})
const aiSummaryNote = computed(() => {
  const meta = [
    aiMetaSubject.value ? `学科 ${aiMetaSubject.value}` : '',
    aiMetaType.value ? `题型 ${aiMetaType.value}` : '',
    aiTaskCount.value ? `目标 ${aiTaskCount.value} 题` : '',
    aiMetaDifficulty.value ? `难度 ${aiMetaDifficulty.value}` : '',
    aiMetaModel.value ? `AI 模型 ${aiMetaModel.value}` : ''
  ].filter(Boolean).join(' · ')
  const prefix = meta ? `${meta}。` : ''
  if (aiGenerating.value) {
    return `${prefix}任务在后端逐题执行，当前已处理 ${aiDoneCount.value} / ${aiTaskCount.value} 题（各题真实状态实时刷新）；关闭面板或刷新页面任务仍会继续。`
  }
  if (aiFailed.value) return `${prefix}任务执行失败，母题与参数已保留，可直接重试。`
  const parts = [`成功 ${aiDoneCount.value} 题`]
  if (aiFailedCount.value) parts.push(`失败 ${aiFailedCount.value} 题`)
  if (aiOtherWarnings.value.length) parts.push(`${aiOtherWarnings.value.length} 条校验提示`)
  return `${prefix}本次任务 ${aiTaskCount.value} 题：${parts.join('，')}。`
})

/** 任务卡片视图（单一出题任务 + 逐题条目，状态来自后端任务项真实状态） */
const aiTaskCards = computed<AiTaskCardView[]>(() => {
  if (!aiTaskCount.value) return []
  return [
    {
      key: 'ai-generate',
      title: aiTaskTitle.value || 'AI 出题任务',
      subtitle: aiTaskSubtitle.value,
      statusText: aiSummaryStatusText.value,
      statusType: aiSummaryStatusType.value,
      busy: aiGenerating.value,
      progressText: `${aiDoneCount.value} / ${aiTaskCount.value} 题`,
      items: aiGenItems.value.map((it) => ({
        key: it.itemId,
        seq: it.seq,
        typeLabel: it.questionType ? questionTypeLabel(it.questionType) : '',
        statusText:
          it.status === 'PENDING'
            ? '待生成'
            : it.status === 'RUNNING'
              ? `AI 正在生成${it.elapsedMs ? `（已用时 ${Math.round(it.elapsedMs / 1000)} 秒）` : '…'}`
              : it.status === 'DONE'
                ? `已完成${it.elapsedMs ? `（${(it.elapsedMs / 1000).toFixed(1)} 秒）` : ''}`
                : `失败：${it.error || '未知原因'}`,
        statusType: it.status === 'DONE' ? 'success' : it.status === 'FAILED' ? 'danger' : it.status === 'RUNNING' ? 'warning' : 'info',
        busy: it.status === 'RUNNING',
        preview: it.draft?.stem,
        retryable: it.status === 'FAILED'
      }))
    }
  ]
})

function startAiTimer() {
  stopAiTimer()
  aiWaitingTimer = setInterval(() => {
    if (aiTaskStartedAt.value) {
      aiElapsedSec.value = Math.floor((performance.now() - aiTaskStartedAt.value) / 1000)
    }
  }, 1000)
}

function stopAiTimer() {
  if (aiWaitingTimer) {
    clearInterval(aiWaitingTimer)
    aiWaitingTimer = null
  }
}

function stopAiPoll() {
  if (aiPollTimer) {
    clearInterval(aiPollTimer)
    aiPollTimer = null
  }
}

/** 把后端任务视图同步到面板（逐题状态、结果、演示模式、校验提示均为真实数据） */
function applyAiTaskView(view: AiGenerateTaskView) {
  aiTaskId.value = view.taskId
  aiTaskCount.value = view.totalItems
  aiTaskTitle.value = view.sourceQuestionId
    ? `AI 出题任务（题库母题 #${view.sourceQuestionId}）`
    : 'AI 出题任务（手动输入母题）'
  aiTaskSubtitle.value = `计划生成 ${view.totalItems} 题 · ${view.modelName || '默认模型'}`
  aiGenItems.value = (view.items || []).map((it) => {
    const draft: AiQuestionDraft | undefined =
      it.status === 'DONE' && it.stem !== null
        ? {
            subject: it.subject || '',
            questionType: it.questionType || '',
            stem: it.stem || '',
            options: it.options || [],
            answer: it.answer || '',
            difficulty: it.difficulty ?? 3
          }
        : undefined
    return {
      itemId: it.itemId,
      seq: it.seq,
      status: it.status as AiGenItemStatus,
      error: it.errorMessage || undefined,
      questionType: it.questionType || undefined,
      draft,
      elapsedMs: it.elapsedMs ?? undefined
    }
  })
  aiDemoMode.value = view.demoMode
  aiWarnings.value = view.warnings || []
  aiSecurityChecks.value = view.securityChecks || []
  // 异步任务按事件编号去重：同一拦截/复核结果轮询多次只提示一次
  notifySecurityChecks(aiSecurityChecks.value, { onViewItem: focusAiItem })
  aiTaskStartedAt.value = Date.parse(view.createdAt)
  aiElapsed.value =
    view.updatedAt && view.createdAt
      ? Math.max(0, Date.parse(view.updatedAt) - Date.parse(view.createdAt))
      : 0
  aiFailed.value = view.status === 'FAILED'
  aiErrorMsg.value = view.errorMsg || ''
  aiDrafts.value = aiGenItems.value
    .filter((it) => it.status === 'DONE' && it.draft)
    .map((it) => ({ ...it.draft!, checked: true }))

  const settled = view.status !== 'PENDING' && view.status !== 'RUNNING'
  aiGenerating.value = !settled
  if (settled) {
    stopAiPoll()
    stopAiTimer()
  } else {
    startAiTimer()
  }
}

/** 查看被拦截/需复核的具体任务项：滚动到对应题目并短暂高亮 */
function focusAiItem(seq: number) {
  const item = aiGenItems.value.find((it) => it.seq === seq)
  if (!item) return
  const element = document.getElementById(`ai-task-item-${item.itemId}`)
  if (!element) return
  element.scrollIntoView({ block: 'center', behavior: 'smooth' })
  element.classList.add('ai-task-item-highlight')
  window.setTimeout(() => element.classList.remove('ai-task-item-highlight'), 2400)
}

async function pollAiTask() {
  if (!aiTaskId.value) return
  try {
    const view = await getAiGenerateTask(aiTaskId.value)
    applyAiTaskView(view)
  } catch (err) {
    stopAiPoll()
    aiGenerating.value = false
    aiErrorMsg.value = err instanceof Error ? err.message : '任务进度查询失败'
  }
}

function startAiPoll() {
  stopAiPoll()
  aiPollTimer = setInterval(pollAiTask, 1500)
}

/** 重置出题会话状态（不动表单参数，避免丢失教师输入） */
function resetAiState() {
  aiStep.value = 1
  aiDrafts.value = []
  aiWarnings.value = []
  aiSecurityChecks.value = []
  aiDemoMode.value = false
  aiElapsed.value = 0
  aiElapsedSec.value = 0
  aiFailed.value = false
  aiErrorMsg.value = ''
  aiGenItems.value = []
  aiTaskCount.value = 0
  aiTaskTitle.value = ''
  aiTaskSubtitle.value = ''
  aiTaskId.value = null
  aiGenerating.value = false
  stopAiTimer()
  stopAiPoll()
}

function ensureAiModels() {
  if (aiModels.value.length) return
  llmModelOptions('VARIANT')
    .then((options) => {
      aiModels.value = options
    })
    .catch(() => {
      aiModels.value = []
    })
}

/** 可作为母题的题目：后端禁止对变式题再次生成变式，列表内不展示变式题避免必然失败 */
const aiSourceOptions = computed(() => list.value.filter((q) => q.sourceType !== 'VARIANT'))

/**
 * 打开出题面板：
 * - 正在生成中 → 恢复进度（不重置，请求仍在进行）
 * - 已有未保存的预览结果 → 恢复预览，避免丢失教师编辑
 * - 本次任务的生成结果/失败状态（未更换母题时）→ 恢复面板
 * - 否则开始新的出题任务
 */
function openAiGenerate(row?: QuestionItem) {
  const targetId = row?.id ?? null
  // 从工具栏打开（未指定母题行）视为查看当前任务；指定了不同母题行才开启新任务
  const sameSource = row === undefined || (aiSourceMode.value === 'bank' && aiSourceQuestionId.value === targetId)
  const hasTaskResult = aiStep.value === 2 && aiGenItems.value.length > 0
  if (row && row.sourceType === 'VARIANT') {
    // 变式题不能作为母题（后端会拒绝），提示后不预选
    ElMessage.warning('变式题不能作为母题再次生成，请选择其他题目作为母题')
    if (!aiGenerating.value && !(aiStep.value === 3 && aiDrafts.value.length)) resetAiState()
    aiVisible.value = true
    ensureAiModels()
    return
  }
  // 生成中 / 未保存的预览 / 未预览的生成结果（同一母题或从工具栏打开）都恢复，避免丢进度
  const resumable = aiGenerating.value || (aiStep.value === 3 && aiDrafts.value.length > 0) || (hasTaskResult && sameSource)
  if (!resumable) {
    resetAiState()
    aiSourceMode.value = 'bank'
    aiSourceQuestionId.value = targetId
  }
  aiVisible.value = true
  ensureAiModels()
  // 优先恢复后端仍在执行的任务（关闭面板/刷新页面后任务继续，重新打开可看到真实逐题进度）
  void restoreRunningTask()
}

/** 恢复后端进行中的出题任务（仅 PENDING/RUNNING，避免展示过期结果） */
async function restoreRunningTask() {
  if (aiGenerating.value) return
  try {
    const view = await latestAiGenerateTask()
    if (!view || view.status === 'COMPLETED' || view.status === 'PARTIAL' || view.status === 'FAILED') return
    applyAiTaskView(view)
    aiStep.value = 2
    if (view.sourceQuestionId) {
      aiSourceMode.value = 'bank'
      aiSourceQuestionId.value = view.sourceQuestionId
    }
    if (view.status === 'PENDING' || view.status === 'RUNNING') {
      aiGenerating.value = true
      startAiPoll()
    }
  } catch {
    // 恢复失败不阻塞面板正常使用
  }
}

function backToStep1() {
  aiStep.value = 1
}

async function generateAi() {
  // 防重复提交：生成中直接忽略（按钮同时处于 loading/disabled）
  if (aiGenerating.value) return
  const payload: Parameters<typeof createAiGenerateTask>[0] = {
    count: aiForm.count,
    difficultyRange: { min: aiForm.min, max: aiForm.max },
    modelId: aiForm.modelId ?? undefined,
    knowledgeIds: aiForm.knowledgeIds.length ? aiForm.knowledgeIds : undefined
  }
  if (aiSourceMode.value === 'bank') {
    if (!aiSourceQuestionId.value) {
      ElMessage.warning('请选择题库母题，或切换为手动输入')
      return
    }
    payload.sourceQuestionId = aiSourceQuestionId.value
  } else {
    if (!aiManual.subject || !aiManual.stem.trim() || !aiManual.answer) {
      ElMessage.warning('请完整填写母题的学科、题干与参考答案')
      return
    }
    payload.source = {
      subject: aiManual.subject,
      questionType: aiManual.questionType,
      stem: aiManual.stem,
      options: null,
      answer: aiManual.answer
    }
  }

  const count = aiForm.count
  aiStep.value = 2
  aiGenerating.value = true
  aiFailed.value = false
  aiErrorMsg.value = ''
  aiDrafts.value = []
  aiWarnings.value = []
  aiDemoMode.value = false
  aiElapsed.value = 0
  // 任务数量来自本次真实请求参数；创建成功前先按请求数量占位（待生成）
  aiTaskCount.value = count
  aiGenItems.value = Array.from({ length: count }, (_, i) => ({
    itemId: -(i + 1),
    seq: i + 1,
    status: 'PENDING' as AiGenItemStatus
  }))
  aiTaskTitle.value =
    aiSourceMode.value === 'bank'
      ? `AI 出题任务（题库母题 #${aiSourceQuestionId.value}）`
      : 'AI 出题任务（手动输入母题）'
  const qType =
    aiSourceMode.value === 'bank'
      ? list.value.find((q) => q.id === aiSourceQuestionId.value)?.questionType ?? ''
      : aiManual.questionType
  const subject =
    aiSourceMode.value === 'bank'
      ? list.value.find((q) => q.id === aiSourceQuestionId.value)?.subject ?? ''
      : aiManual.subject
  const modelName = aiModels.value.find((m) => m.id === aiForm.modelId)?.name || '默认模型'
  aiMetaSubject.value = subject
  aiMetaType.value = qType ? questionTypeLabel(qType) : ''
  aiMetaDifficulty.value = `${aiForm.min}-${aiForm.max}`
  aiMetaModel.value = modelName
  aiTaskSubtitle.value = `计划生成 ${count} 题${qType ? ` · ${questionTypeLabel(qType)}` : ''} · ${modelName}`
  aiTaskStartedAt.value = performance.now()
  startAiTimer()

  try {
    const created = await createAiGenerateTask(payload)
    aiTaskId.value = created.taskId
    // 立即拉一次真实状态（后端逐题执行，轮询展示每题进度）
    await pollAiTask()
    if (aiTaskId.value) startAiPoll()
  } catch (err) {
    // 创建失败保留母题与参数，给出明确重试入口
    aiFailed.value = true
    aiErrorMsg.value = err instanceof Error ? err.message : '任务创建失败，请稍后重试'
    if (err instanceof ApiError) {
      // 安全类错误由专用弹窗提示（request.ts 已跳过全局消息，保证只弹一次）
      showSecurityErrorDialog(err, { onEditInput: () => { aiStep.value = 1 } })
    }
    aiGenItems.value = Array.from({ length: count }, (_, i) => ({
      itemId: -(i + 1),
      seq: i + 1,
      status: 'FAILED' as AiGenItemStatus,
      error: aiErrorMsg.value
    }))
    aiGenerating.value = false
    stopAiTimer()
  }
}

/** 失败题目单独重试（后端只重跑该题，已完成题目不受影响） */
async function retryAiItem(key: string | number) {
  const item = aiGenItems.value.find((it) => it.itemId === Number(key))
  if (!item || item.status !== 'FAILED') return
  try {
    await retryAiGenerateItem(item.itemId)
    aiFailed.value = false
    aiGenerating.value = true
    startAiPoll()
    await pollAiTask()
  } catch (err) {
    ElMessage.warning(err instanceof Error ? err.message : '重试失败，请稍后再试')
  }
}

/** 生成完成 → 进入预览编辑（明确的下一步操作） */
function goToPreview() {
  if (!aiDrafts.value.length) return
  aiStep.value = 3
}

async function saveAiDrafts() {
  const items = aiDrafts.value.filter((d) => d.checked)
  if (!items.length) {
    ElMessage.warning('请至少勾选一道题')
    return
  }
  const sourceQuestionId =
    aiSourceMode.value === 'bank' ? aiSourceQuestionId.value ?? undefined : undefined
  aiSaving.value = true
  try {
    const result = await saveAiQuestions({
      items: items.map((d) => ({
        subject: d.subject,
        questionType: d.questionType,
        stem: d.stem,
        options: d.options || [],
        answer: d.answer,
        difficulty: d.difficulty,
        knowledgeIds: aiForm.knowledgeIds.length ? aiForm.knowledgeIds : undefined
      })),
      sourceQuestionId
    })
    ElMessage.success(`已保存 ${result.ids.length} 道题（已审核通过）`)
    aiVisible.value = false
    resetAiState() // 已入库，下次打开从参数填写重新开始
    await load()
  } finally {
    aiSaving.value = false
  }
}

onBeforeUnmount(() => {
  stopAiTimer()
  stopAiPoll()
})

const rules = {
  subject: [{ required: true, message: '请选择学科', trigger: 'change' }],
  questionType: [{ required: true, message: '请选择题型', trigger: 'change' }],
  stem: [{ required: true, message: '请输入题干', trigger: 'blur' }],
  answer: [{ required: true, message: '请输入参考答案', trigger: 'blur' }],
  difficulty: [{ required: true, message: '请选择难度', trigger: 'change' }]
}

async function load() {
  loading.value = true
  try {
    const data = await pageQuestions({
      page: query.page,
      size: query.size,
      subject: query.subject || undefined,
      type: query.type || undefined,
      difficulty: query.difficulty || undefined,
      keyword: query.keyword || undefined,
      reviewStatus: query.reviewStatus || undefined
    })
    list.value = data.list
    total.value = data.total
  } finally {
    loading.value = false
  }
}

function resetForm() {
  Object.assign(form, {
    subject: '',
    questionType: 'SINGLE_CHOICE',
    stem: '',
    options: [
      { key: 'A', content: '' },
      { key: 'B', content: '' },
      { key: 'C', content: '' },
      { key: 'D', content: '' }
    ],
    answer: '',
    difficulty: 3,
    knowledgeIds: [],
    visibility: 'PUBLIC'
  })
}

function openCreate() {
  editingId.value = null
  resetForm()
  dialogVisible.value = true
}

async function openEdit(row: QuestionItem) {
  const detail = await getQuestion(row.id)
  editingId.value = row.id
  Object.assign(form, {
    subject: detail.subject,
    questionType: detail.questionType,
    stem: detail.stem,
    options: detail.options?.length ? detail.options.map((item) => ({ ...item })) : [],
    answer: detail.answer,
    difficulty: detail.difficulty,
    knowledgeIds: detail.knowledgeIds || [],
    visibility: detail.visibility || 'PUBLIC'
  })
  dialogVisible.value = true
}

function addOption() {
  const key = String.fromCharCode(65 + form.options.length)
  form.options.push({ key, content: '' })
}

function removeOption(index: number) {
  form.options.splice(index, 1)
}

async function save() {
  await formRef.value.validate()
  saving.value = true
  try {
    const payload: QuestionForm = {
      ...form,
      options: isChoice.value ? form.options : []
    }
    if (editingId.value) {
      await updateQuestion(editingId.value, payload)
      ElMessage.success('试题已更新')
    } else {
      await createQuestion(payload)
      ElMessage.success('试题已创建')
    }
    dialogVisible.value = false
    await load()
  } finally {
    saving.value = false
  }
}

async function remove(row: QuestionItem) {
  await ElMessageBox.confirm(`确认删除试题 #${row.id}？`, '删除确认', { type: 'warning' })
  await deleteQuestion(row.id)
  ElMessage.success('已删除')
  await load()
}

async function openVariants(row: QuestionItem) {
  variantTarget.value = row
  variantVisible.value = true
  variantWarnings.value = []
  variants.value = []
  await loadVariants()
}

async function loadVariants() {
  if (!variantTarget.value) return
  variants.value = await listVariants(variantTarget.value.id)
}

async function generate() {
  if (!variantTarget.value) return
  variantLoading.value = true
  try {
    const result = await generateVariants(variantTarget.value.id, {
      count: variantForm.count,
      knowledgeIds: [],
      difficultyRange: { min: variantForm.min, max: variantForm.max }
    })
    variantWarnings.value = result.warnings || []
    ElMessage.success(`已生成 ${result.variantIds.length} 道变式题，均待审核`)
    await loadVariants()
    await load()
  } finally {
    variantLoading.value = false
  }
}

async function review(variant: QuestionDetail, decision: 'APPROVE' | 'REJECT') {
  let comment = ''
  if (decision === 'REJECT') {
    const result = await ElMessageBox.prompt('请输入驳回原因（可选）', '驳回变式题', {
      inputPlaceholder: '例如：偏离原知识点'
    })
    comment = result.value || ''
  }
  await reviewVariant(variant.id, decision, comment)
  ElMessage.success(decision === 'APPROVE' ? '已通过审核' : '已驳回')
  await loadVariants()
  await load()
}

onMounted(async () => {
  tree.value = await knowledgeTree()
  await load()
})
</script>

<template>
  <div class="page">
    <h2 class="page-title">题库管理</h2>

    <div class="panel">
      <div class="filters">
        <el-select v-model="query.subject" placeholder="学科" clearable>
          <el-option v-for="item in subjects" :key="item" :label="item" :value="item" />
        </el-select>
        <el-select v-model="query.type" placeholder="题型" clearable>
          <el-option v-for="item in questionTypeOptions" :key="item.value" :label="item.label" :value="item.value" />
        </el-select>
        <el-select v-model="query.difficulty" placeholder="难度" clearable>
          <el-option v-for="item in difficultyOptions" :key="item.value" :label="item.label" :value="item.value" />
        </el-select>
        <el-select v-model="query.reviewStatus" placeholder="审核状态" clearable>
          <el-option label="已通过" value="APPROVED" />
          <el-option label="待审核" value="PENDING_REVIEW" />
          <el-option label="已驳回" value="REJECTED" />
        </el-select>
        <el-input v-model="query.keyword" placeholder="题干关键词" clearable />
        <el-button type="primary" @click="query.page = 1; load()">查询</el-button>
        <el-button type="success" @click="openAiGenerate()">AI 出题</el-button>
        <el-button @click="openCreate">新增试题</el-button>
      </div>

      <el-table v-loading="loading" :data="list" empty-text="暂无试题">
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column prop="subject" label="学科" width="80" />
        <el-table-column label="题型" width="110">
          <template #default="{ row }">{{ questionTypeLabel(row.questionType) }}</template>
        </el-table-column>
        <el-table-column label="题干" min-width="240">
          <template #default="{ row }">
            <el-tooltip :content="row.stem" placement="top" :show-after="500">
              <div class="ellipsis">{{ row.stem }}</div>
            </el-tooltip>
          </template>
        </el-table-column>
        <el-table-column label="难度" width="90">
          <template #default="{ row }">{{ difficultyLabel(row.difficulty) }}</template>
        </el-table-column>
        <el-table-column label="审核" width="100">
          <template #default="{ row }">
            <el-tag :type="row.reviewStatus === 'APPROVED' ? 'success' : row.reviewStatus === 'REJECTED' ? 'danger' : 'warning'" size="small">
              {{ labelOf(reviewStatusLabels, row.reviewStatus) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="可见性" width="90">
          <template #default="{ row }">{{ row.visibility === 'PRIVATE' ? '私有' : '公开' }}</template>
        </el-table-column>
        <el-table-column label="创建时间" width="165">
          <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="230" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
            <el-button link type="primary" @click="openVariants(row)">变式</el-button>
            <el-button link type="success" @click="openAiGenerate(row)">AI 出题</el-button>
            <el-button link type="danger" @click="remove(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="table-footer">
        <el-pagination
          v-model:current-page="query.page"
          v-model:page-size="query.size"
          :total="total"
          layout="total, prev, pager, next"
          @current-change="load"
        />
      </div>
    </div>

    <el-dialog v-model="dialogVisible" :title="editingId ? '编辑试题' : '新增试题'" width="760px" destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="90px">
        <el-form-item label="学科" prop="subject">
          <el-select v-model="form.subject" placeholder="请选择学科" style="width: 100%">
            <el-option v-for="item in subjects" :key="item" :label="item" :value="item" />
          </el-select>
        </el-form-item>
        <el-form-item label="题型" prop="questionType">
          <el-select v-model="form.questionType" style="width: 100%">
            <el-option v-for="item in questionTypeOptions" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="题干" prop="stem">
          <el-input v-model="form.stem" type="textarea" :rows="4" placeholder="请输入题干" />
        </el-form-item>
        <el-form-item v-if="isChoice" label="选项">
          <div style="width: 100%">
            <div v-for="(option, index) in form.options" :key="index" class="option-row">
              <el-input v-model="option.key" style="width: 70px" placeholder="标识" />
              <el-input v-model="option.content" placeholder="选项内容" />
              <el-button link type="danger" @click="removeOption(index)">删除</el-button>
            </div>
            <el-button link type="primary" @click="addOption">添加选项</el-button>
          </div>
        </el-form-item>
        <el-form-item label="参考答案" prop="answer">
          <el-input v-model="form.answer" placeholder="单选填 A，多选用逗号分隔（如 A,C）" />
        </el-form-item>
        <el-form-item label="难度" prop="difficulty">
          <el-select v-model="form.difficulty" style="width: 160px">
            <el-option v-for="item in difficultyOptions" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="知识点">
          <el-select v-model="form.knowledgeIds" multiple filterable placeholder="可多选" style="width: 100%">
            <el-option v-for="item in knowledgeOptions" :key="item.id" :label="item.label" :value="item.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="可见性">
          <el-select v-model="form.visibility" style="width: 100%">
            <el-option v-for="item in visibilityOptions" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="aiVisible" title="可视化 AI 出题" width="960px" destroy-on-close :close-on-click-modal="!aiGenerating" :close-on-press-escape="!aiGenerating">
      <el-steps :active="aiStep - 1" align-center style="margin-bottom: 18px">
        <el-step title="母题与参数" />
        <el-step title="AI 生成" />
        <el-step title="预览编辑与保存" />
      </el-steps>

      <AiSecurityPanel :checks="aiSecurityChecks" item-unit="题" title="出题安全检查" />

      <!-- 步骤 1：母题与参数 -->
      <div v-if="aiStep === 1">
        <el-form label-width="90px">
          <el-form-item label="母题来源">
            <el-radio-group v-model="aiSourceMode">
              <el-radio value="bank">从题库选择</el-radio>
              <el-radio value="manual">手动输入</el-radio>
            </el-radio-group>
          </el-form-item>
          <template v-if="aiSourceMode === 'bank'">
            <el-form-item label="题库母题" required>
              <el-select
                v-model="aiSourceQuestionId"
                filterable
                placeholder="请选择母题（仅列出当前题库可见试题）"
                style="width: 100%"
              >
                <el-option
                  v-for="item in aiSourceOptions"
                  :key="item.id"
                  :label="`#${item.id} [${questionTypeLabel(item.questionType)}] ${item.stem.slice(0, 40)}`"
                  :value="item.id"
                />
              </el-select>
            </el-form-item>
          </template>
          <template v-else>
            <el-form-item label="学科" required>
              <el-select v-model="aiManual.subject" style="width: 220px">
                <el-option v-for="item in subjects" :key="item" :label="item" :value="item" />
              </el-select>
            </el-form-item>
            <el-form-item label="题型">
              <el-select v-model="aiManual.questionType" style="width: 220px">
                <el-option v-for="item in questionTypeOptions" :key="item.value" :label="item.label" :value="item.value" />
              </el-select>
            </el-form-item>
            <el-form-item label="母题题干" required>
              <el-input v-model="aiManual.stem" type="textarea" :rows="3" placeholder="请输入母题题干" />
            </el-form-item>
            <el-form-item label="参考答案" required>
              <el-input v-model="aiManual.answer" placeholder="母题参考答案" />
            </el-form-item>
          </template>
          <el-form-item label="生成数量">
            <el-input-number v-model="aiForm.count" :min="1" :max="10" />
          </el-form-item>
          <el-form-item label="难度范围">
            <el-input-number v-model="aiForm.min" :min="1" :max="5" /> 至
            <el-input-number v-model="aiForm.max" :min="1" :max="5" />
          </el-form-item>
          <el-form-item label="知识点">
            <el-select v-model="aiForm.knowledgeIds" multiple filterable placeholder="可多选（不选则沿用母题绑定）" style="width: 100%">
              <el-option v-for="item in knowledgeOptions" :key="item.id" :label="item.label" :value="item.id" />
            </el-select>
          </el-form-item>
          <el-form-item>
            <template #label>
              <span class="ai-model-label"><el-icon><Cpu /></el-icon> AI 生成模型</span>
            </template>
            <el-select v-model="aiForm.modelId" class="model-select ai-model-select" clearable placeholder="默认模型（不选择则使用系统默认出题模型）" style="width: 100%">
              <el-option
                v-for="item in aiModels"
                :key="item.id"
                :label="item.name"
                :value="item.id"
                :title="item.modelId"
              />
            </el-select>
            <span class="ai-model-hint">仅作用于本次出题任务；任务执行期间模型锁定，不会随切换改变已提交的调用</span>
          </el-form-item>
        </el-form>
      </div>

      <!-- 步骤 2：AI 出题任务进度（复用 AI 批改同一套任务面板；状态全部来自真实请求与响应） -->
      <div v-else-if="aiStep === 2">
        <el-alert
          v-if="aiFailed"
          type="error"
          :closable="false"
          show-icon
          style="margin-bottom: 10px"
          :title="`AI 出题失败：${aiErrorMsg || '模型调用异常，请稍后重试'}`"
        />
        <el-alert
          v-if="aiDemoMode"
          type="warning"
          :closable="false"
          show-icon
          style="margin-bottom: 10px"
          title="[DEMO-MODE] 当前为演示模式输出，请在管理员端配置真实模型后重新生成"
        />
        <el-alert
          v-for="(warning, index) in aiOtherWarnings"
          :key="index"
          :title="warning"
          type="warning"
          :closable="false"
          style="margin-bottom: 8px"
        />

        <AiTaskPanel
          :summary-done="aiDoneCount"
          :summary-total="aiTaskCount"
          unit="题"
          :summary-status-text="aiSummaryStatusText"
          :summary-status-type="aiSummaryStatusType"
          :summary-busy="aiGenerating"
          :summary-note="aiSummaryNote"
          :tasks="aiTaskCards"
          :empty-text="'尚未提交出题请求'"
          @retry="retryAiItem"
        >
          <template #footer>
            <span v-if="aiGenerating" class="ai-wait-hint">
              任务在后端逐题执行（每题真实调用模型），可关闭面板；任务会继续执行，重新打开可恢复进度
            </span>
          </template>
        </AiTaskPanel>
      </div>

      <!-- 步骤 3：预览编辑与勾选 -->
      <div v-else-if="aiStep === 3">
        <el-alert type="info" :closable="false" style="margin-bottom: 10px"
          :title="`生成完成，耗时 ${aiElapsed} ms；题目校验通过 ${aiDrafts.length} 道候选题${aiWarnings.length ? `，另有 ${aiWarnings.length} 条校验提示` : ''}，已勾选 ${aiCheckedCount} 道`" />
        <el-alert v-if="aiDemoMode" type="warning" :closable="false" style="margin-bottom: 10px"
          title="[DEMO-MODE] 当前为演示模式输出，请在管理员端配置真实模型后重新生成" />
        <el-alert
          v-for="(warning, index) in aiWarnings"
          :key="index"
          :title="warning"
          type="warning"
          :closable="false"
          style="margin-bottom: 8px"
        />
        <div v-if="!aiDrafts.length" class="ai-empty">本次未生成有效题目，可返回上一步调整参数重试</div>
        <div v-for="(draft, index) in aiDrafts" :key="index" class="draft-card">
          <div class="draft-head">
            <el-checkbox v-model="draft.checked">第 {{ index + 1 }} 题</el-checkbox>
            <el-select v-model="draft.difficulty" size="small" style="width: 110px">
              <el-option v-for="item in difficultyOptions" :key="item.value" :label="item.label" :value="item.value" />
            </el-select>
          </div>
          <el-input v-model="draft.stem" type="textarea" :rows="3" placeholder="题干" />
          <div v-if="draft.options && draft.options.length" class="draft-options">
            <div v-for="(option, oi) in draft.options" :key="oi" class="option-row">
              <el-input v-model="option.key" style="width: 70px" placeholder="标识" />
              <el-input v-model="option.content" placeholder="选项内容" />
            </div>
          </div>
          <div class="draft-answer">
            <span class="muted">参考答案：</span>
            <el-input v-model="draft.answer" placeholder="参考答案" />
          </div>
        </div>
      </div>

      <template #footer>
        <template v-if="aiStep === 1">
          <el-button @click="aiVisible = false">取消</el-button>
          <el-button type="primary" :loading="aiGenerating" :disabled="aiGenerating" @click="generateAi">开始生成</el-button>
        </template>
        <template v-else-if="aiStep === 2">
          <template v-if="aiGenerating">
            <el-button @click="aiVisible = false">关闭面板（任务后台继续）</el-button>
          </template>
          <template v-else-if="aiFailed">
            <el-button @click="aiVisible = false">关闭</el-button>
            <el-button @click="backToStep1">返回调整参数</el-button>
            <el-button type="primary" :loading="aiGenerating" @click="generateAi">重试</el-button>
          </template>
          <template v-else>
            <el-button @click="aiVisible = false">关闭</el-button>
            <el-button @click="backToStep1">返回调整参数</el-button>
            <el-button :disabled="aiGenerating" @click="generateAi">重新生成</el-button>
            <el-button type="primary" :disabled="!aiDrafts.length" @click="goToPreview">
              预览并编辑（{{ aiDrafts.length }} 道）
            </el-button>
          </template>
        </template>
        <template v-else>
          <el-button @click="backToStep1">上一步（调整参数）</el-button>
          <el-button @click="generateAi" :loading="aiGenerating">重新生成</el-button>
          <el-button type="primary" :loading="aiSaving" :disabled="!aiCheckedCount" @click="saveAiDrafts">
            保存勾选的 {{ aiCheckedCount }} 道题
          </el-button>
        </template>
      </template>
    </el-dialog>

    <el-dialog v-model="variantVisible" title="AI 变式题" width="860px" destroy-on-close>
      <div class="filters">
        <span>生成数量</span>
        <el-input-number v-model="variantForm.count" :min="1" :max="10" />
        <span>难度范围</span>
        <el-input-number v-model="variantForm.min" :min="1" :max="5" />
        <el-input-number v-model="variantForm.max" :min="1" :max="5" />
        <el-button type="primary" :loading="variantLoading" @click="generate">生成变式题</el-button>
      </div>
      <el-alert
        v-for="(warning, index) in variantWarnings"
        :key="index"
        :title="warning"
        type="warning"
        :closable="false"
        style="margin-bottom: 8px"
      />
      <el-table :data="variants" empty-text="暂无变式题">
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column prop="stem" label="题干" min-width="260" show-overflow-tooltip />
        <el-table-column label="难度" width="90">
          <template #default="{ row }">{{ difficultyLabel(row.difficulty) }}</template>
        </el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="row.reviewStatus === 'APPROVED' ? 'success' : row.reviewStatus === 'REJECTED' ? 'danger' : 'warning'" size="small">
              {{ labelOf(reviewStatusLabels, row.reviewStatus) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="150">
          <template #default="{ row }">
            <el-button
              v-if="row.reviewStatus !== 'APPROVED'"
              link
              type="success"
              @click="review(row, 'APPROVE')"
            >
              通过
            </el-button>
            <el-button v-if="row.reviewStatus !== 'REJECTED'" link type="danger" @click="review(row, 'REJECT')">
              驳回
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-dialog>
  </div>
</template>

<style scoped>
.ellipsis {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.option-row {
  display: flex;
  gap: 8px;
  align-items: center;
  margin-bottom: 8px;
}

/* 生成中的等待提示（真实计时，不伪造阶段） */
.ai-wait-hint {
  font-size: 12px;
  line-height: 1.5;
  color: var(--el-text-color-secondary);
}

.ai-empty {
  text-align: center;
  color: var(--el-text-color-secondary);
  padding: 24px 0;
}

/* AI 模型选择器醒目化 */
.model-select :deep(.el-select__wrapper) {
  background: var(--el-color-primary-light-9);
  border: 1px solid var(--el-color-primary-light-5);
  font-weight: 600;
}

.draft-card {
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
  padding: 12px;
  margin-bottom: 12px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.draft-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.draft-answer {
  display: flex;
  align-items: center;
  gap: 8px;
}

.muted {
  color: var(--el-text-color-secondary);
  white-space: nowrap;
}

/* 「查看该题」定位高亮（子组件内的任务项） */
:deep(.ai-task-item-highlight) {
  background: var(--el-color-warning-light-9);
  transition: background 0.3s;
}
</style>
