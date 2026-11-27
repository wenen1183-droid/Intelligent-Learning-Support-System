<script setup lang="ts">
/**
 * V2.11 教师触发的 AI 批改面板（抽屉）：
 * 题目选择 → 真实任务进度（轮询后端，非定时器伪造）→ 结果确认采用。
 * 关闭面板不取消任务；重新打开自动恢复进行中任务的进度。
 * 客观题走规则判分不消耗大模型；已人工调整的成绩采用时自动跳过保护。
 */
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { Cpu } from '@element-plus/icons-vue'
import { getAssignment, getSubmission } from '@/api/assignments'
import { applyGradeTask, createGradeTask, getGradeTask, latestGradeTasks, retryGradeTaskItem } from '@/api/gradeTasks'
import { llmModelOptions } from '@/api/llmModels'
import type { AssignmentQuestion, AiSecurityCheckItem, GradeTaskView, LlmModelOption, SubmissionItem } from '@/types/api'
import { questionTypeLabel } from '@/utils/format'
import AiTaskPanel from '@/components/ai/AiTaskPanel.vue'
import AiSecurityPanel from '@/components/ai/AiSecurityPanel.vue'
import type { AiTaskCardView, AiTaskStatusType } from '@/components/ai/aiTaskTypes'
import { notifySecurityChecks, showSecurityErrorDialog } from '@/composables/useSecurityNotice'
import { ApiError } from '@/api/request'

const props = defineProps<{
  modelValue: boolean
  assignmentId: number
  assignmentTitle: string
  submissions: SubmissionItem[]
}>()

const emit = defineEmits<{
  (e: 'update:modelValue', v: boolean): void
  (e: 'applied'): void
}>()

type Phase = 'select' | 'running' | 'result'
const phase = ref<Phase>('select')
const loading = ref(false)
const starting = ref(false)

const questions = ref<AssignmentQuestion[]>([])
const selectedQids = ref<number[]>([])
const models = ref<LlmModelOption[]>([])
const modelId = ref<number | null>(null)

// 单份提交时展示学生作答与当前得分
const answerMap = ref<Record<number, { studentAnswer: string | null; score: number | null; gradeStatus: string }>>({})

// 运行/结果阶段：每个提交一个任务
const tasks = ref<GradeTaskView[]>([])
const applySelection = ref<Record<number, number[]>>({}) // taskId -> 勾选采用的 questionId
const applying = ref(false)
let pollTimer: ReturnType<typeof setInterval> | null = null

/** 所有任务的后端真实安全检查记录（按任务项展开） */
const securityChecks = computed<AiSecurityCheckItem[]>(() =>
  tasks.value.flatMap((task) => task.securityChecks || [])
)

const single = computed(() => props.submissions.length === 1)

const objectiveTypes = ['SINGLE_CHOICE', 'MULTIPLE_CHOICE', 'TRUE_FALSE']
function isObjective(q: AssignmentQuestion) {
  return objectiveTypes.includes(q.questionType)
}

/** 可批改题（有作答记录的单份场景不过滤——后端会跳过无作答项并说明） */
const selectableQids = computed(() => questions.value.map((q) => q.questionId))
const selectedCount = computed(() => selectedQids.value.length)

function toggleAll() {
  selectedQids.value = selectableQids.value.length ? selectableQids.value.slice() : []
}

function clearAll() {
  selectedQids.value = []
}

/** 仅未批改题：单份提交时按当前状态过滤；多份时不可用 */
function selectUngraded() {
  selectedQids.value = questions.value
    .filter((q) => {
      const a = answerMap.value[q.questionId]
      return !a || a.gradeStatus !== 'GRADED'
    })
    .map((q) => q.questionId)
}

/** 仅主观题 */
function selectSubjective() {
  selectedQids.value = questions.value.filter((q) => !isObjective(q)).map((q) => q.questionId)
}

watch(
  () => props.modelValue,
  async (v) => {
    if (v) await init()
    else stopPoll()
  }
)

async function init() {
  loading.value = true
  phase.value = 'select'
  tasks.value = []
  applySelection.value = {}
  try {
    const [assignment, modelOpts] = await Promise.all([
      getAssignment(props.assignmentId),
      llmModelOptions('GRADE')
    ])
    questions.value = assignment.items
    models.value = modelOpts
    modelId.value = modelOpts[0]?.id ?? null
    // 单份提交时预取学生作答（展示当前得分与状态）
    if (single.value) {
      const detail = await getSubmission(props.submissions[0].id)
      answerMap.value = Object.fromEntries(
        detail.items.map((it) => [
          it.questionId,
          { studentAnswer: it.studentAnswer, score: it.score, gradeStatus: it.gradeStatus }
        ])
      )
    } else {
      answerMap.value = {}
    }
    // 默认勾选全部题目
    selectedQids.value = questions.value.map((q) => q.questionId)

    // 恢复：已有进行中或未采用的任务 → 直接进入对应阶段
    const latest = await latestGradeTasks(props.submissions.map((s) => s.id))
    if (latest.length) {
      const running = latest.filter((t) => t.status === 'PENDING' || t.status === 'RUNNING')
      const settled = latest.filter((t) => t.status === 'COMPLETED' || t.status === 'PARTIAL')
      if (running.length) {
        tasks.value = running
        phase.value = 'running'
        syncSecurityNotices()
        startPoll()
        return
      }
      if (settled.length && latest.every((t) => t.status !== 'APPLIED')) {
        tasks.value = settled
        initApplySelection()
        phase.value = 'result'
        syncSecurityNotices()
        return
      }
    }
  } finally {
    loading.value = false
  }
}

async function start() {
  starting.value = true
  try {
    const res = await createGradeTask({
      submissionIds: props.submissions.map((s) => s.id),
      questionIds: selectedQids.value,
      modelId: modelId.value
    })
    if (res.skipped?.length) {
      ElMessage.warning(`已跳过 ${res.skipped.length} 份提交：${res.skipped.map((s) => `#${s.submissionId} ${s.reason}`).join('；')}`)
    }
    const ids = res.taskIds || []
    if (!ids.length) {
      ElMessage.warning('没有可批改的提交')
      return
    }
    tasks.value = await Promise.all(ids.map((id) => getGradeTask(id)))
    phase.value = 'running'
    syncSecurityNotices()
    startPoll()
  } catch (err) {
    if (err instanceof ApiError) {
      // 安全类错误由专用弹窗提示（request.ts 已跳过全局消息）
      showSecurityErrorDialog(err, { onEditInput: () => undefined })
    }
    throw err
  } finally {
    starting.value = false
  }
}

function startPoll() {
  stopPoll()
  pollTimer = setInterval(async () => {
    await refreshTasks()
    const allSettled = tasks.value.every(
      (t) => t.status !== 'PENDING' && t.status !== 'RUNNING'
    )
    if (allSettled) {
      stopPoll()
      initApplySelection()
      phase.value = 'result'
    }
  }, 2500)
}

function stopPoll() {
  if (pollTimer) {
    clearInterval(pollTimer)
    pollTimer = null
  }
}

async function refreshTasks() {
  tasks.value = await Promise.all(tasks.value.map((t) => getGradeTask(t.id)))
  syncSecurityNotices()
}

/** 安全检查弹窗：同一事件只提示一次，批量命中合并 */
function syncSecurityNotices() {
  notifySecurityChecks(securityChecks.value, {
    onViewItem: focusGradeItem,
    onManualReview: focusGradeItem
  })
}

/** 定位到具体题目（结果阶段与进度阶段都可定位） */
function focusGradeItem(seq: number) {
  const item = tasks.value.flatMap((task) => task.items).find((it) => it.seq === seq)
  if (!item) return
  const element = document.getElementById(`grade-item-${item.itemId}`)
  if (!element) return
  element.scrollIntoView({ block: 'center', behavior: 'smooth' })
  element.classList.add('gt-item-highlight')
  window.setTimeout(() => element.classList.remove('gt-item-highlight'), 2400)
}

async function retryItem(itemId: number) {
  await retryGradeTaskItem(itemId)
  ElMessage.success('已重新提交该题批改')
  await refreshTasks()
}

/** 任务面板重试事件（key 即 itemId） */
function onPanelRetry(key: string | number) {
  retryItem(Number(key))
}

function initApplySelection() {
  const sel: Record<number, number[]> = {}
  for (const t of tasks.value) {
    sel[t.id] = t.items
      .filter((it) => it.itemStatus === 'DONE' && !it.teacherAdjusted)
      .map((it) => it.questionId)
  }
  applySelection.value = sel
}

function checkedOf(taskId: number) {
  return applySelection.value[taskId] ?? []
}

function toggleApply(taskId: number, qid: number, checked: boolean) {
  const cur = new Set(applySelection.value[taskId] ?? [])
  if (checked) cur.add(qid)
  else cur.delete(qid)
  applySelection.value[taskId] = Array.from(cur)
}

async function applyTask(taskId: number) {
  applying.value = true
  try {
    const res = await applyGradeTask(taskId, checkedOf(taskId))
    const parts: string[] = [`已采用 ${res.appliedQuestionIds.length} 题`]
    if (res.skippedProtected?.length) {
      parts.push(`${res.skippedProtected.length} 题因教师已人工调整被保护（未覆盖）`)
    }
    if (res.skippedOther?.length) {
      parts.push(`${res.skippedOther.length} 题未采用（${res.skippedOther.map((s) => s.reason).join('；')}）`)
    }
    ElMessage.success(parts.join('；'))
    await refreshTasks()
    emit('applied')
  } finally {
    applying.value = false
  }
}

/** 汇总：全部任务合计已处理题数 */
const totalDone = computed(() => tasks.value.reduce((s, t) => s + t.doneItems, 0))
const totalAll = computed(() => tasks.value.reduce((s, t) => s + t.totalItems, 0))

const statusText: Record<string, string> = {
  PENDING: '待处理',
  RUNNING: 'AI 批改中',
  DONE: '已完成',
  FAILED: '失败',
  SKIPPED: '跳过',
  BLOCKED: '已拦截（未提交 AI）',
  REVIEW: '待人工复核'
}
const taskStatusText: Record<string, string> = {
  PENDING: '排队中',
  RUNNING: 'AI 批改中',
  COMPLETED: '已完成',
  PARTIAL: '部分完成',
  FAILED: '失败',
  APPLIED: '已采用'
}

/** 条目状态 → 面板标签样式（颜色 + 图标 + 文字三重表达） */
function itemStatusType(s: string): AiTaskStatusType {
  if (s === 'DONE') return 'success'
  if (s === 'FAILED' || s === 'BLOCKED') return 'danger'
  if (s === 'RUNNING' || s === 'REVIEW') return 'warning'
  return 'info'
}

function taskStatusType(s: string): AiTaskStatusType {
  if (s === 'COMPLETED' || s === 'APPLIED') return 'success'
  if (s === 'FAILED') return 'danger'
  if (s === 'PARTIAL' || s === 'RUNNING') return 'warning'
  return 'info'
}

/** 运行阶段的卡片视图（来自后端真实任务状态） */
const runningCards = computed<AiTaskCardView[]>(() =>
  tasks.value.map((t) => ({
    key: t.id,
    title: t.submission?.studentName || `提交 #${t.id}`,
    subtitle: `第 ${t.submission?.attemptNo ?? '-'} 次作答 · ${t.modelName || '默认模型'}`,
    statusText: taskStatusText[t.status] || t.status,
    statusType: taskStatusType(t.status),
    busy: t.status === 'PENDING' || t.status === 'RUNNING',
    progressText: `${t.doneItems} / ${t.totalItems} 题`,
    items: t.items.map((it) => ({
      key: it.itemId,
      seq: it.seq,
      typeLabel: it.questionType ? questionTypeLabel(it.questionType) : '',
      statusText:
        it.itemStatus === 'BLOCKED'
          ? `已拦截：${it.errorMessage || '未提交给 AI'}`
          : it.itemStatus === 'REVIEW'
            ? `待人工复核：${it.errorMessage || '结果未采用'}`
            : it.itemStatus === 'FAILED'
              ? `失败：${it.errorMessage || '未知原因'}`
              : it.itemStatus === 'SKIPPED'
                ? `跳过：${it.errorMessage || '不适用'}`
                : statusText[it.itemStatus] || it.itemStatus,
      statusType: itemStatusType(it.itemStatus),
      busy: it.itemStatus === 'RUNNING',
      retryable: it.itemStatus === 'FAILED'
    }))
  }))
)

const runningNote = computed(
  () => '进度来自后端真实任务结果；关闭面板不会取消任务，重新打开可恢复查看'
)
const runningStatusText = computed(() => {
  const allSettled = tasks.value.every((t) => t.status !== 'PENDING' && t.status !== 'RUNNING')
  return allSettled ? '处理完成' : 'AI 正在处理'
})

function close() {
  stopPoll()
  emit('update:modelValue', false)
}

onBeforeUnmount(stopPoll)

defineExpose({ stopPoll })
</script>

<template>
  <el-drawer
    :model-value="modelValue"
    title="AI 批改"
    size="62%"
    destroy-on-close
    @update:model-value="(v: boolean) => emit('update:modelValue', v)"
    @closed="stopPoll"
  >
    <div v-loading="loading" class="gt-body">
      <AiSecurityPanel :checks="securityChecks" item-unit="题" title="批改安全检查" />

      <!-- ====== 阶段一：题目选择 ====== -->
      <template v-if="phase === 'select'">
        <div class="gt-info">
          <div class="gt-info-row">
            <span>作业：{{ assignmentTitle }}</span>
            <span>提交：{{ submissions.length }} 份（按具体提交与作答次数绑定）</span>
          </div>
          <div class="gt-info-row muted">
            客观题（单选 / 判断）使用规则判分，不消耗大模型调用；主观题由所选模型批改。
            未勾选的题目保持原结果不变。
          </div>
        </div>

        <div class="gt-tools">
          <el-button size="small" @click="toggleAll">全选</el-button>
          <el-button size="small" @click="clearAll">取消全选</el-button>
          <el-button size="small" :disabled="!single" @click="selectUngraded">仅未批改题</el-button>
          <el-button size="small" @click="selectSubjective">仅主观题</el-button>
          <span class="muted gt-selected">已选 {{ selectedCount }} 题</span>
        </div>

        <el-table :data="questions" size="small" border>
          <el-table-column width="46" align="center">
            <template #default="{ row }">
              <el-checkbox
                :model-value="selectedQids.includes(row.questionId)"
                @change="(v: boolean) => v ? selectedQids.push(row.questionId) : selectedQids = selectedQids.filter((id) => id !== row.questionId)"
              />
            </template>
          </el-table-column>
          <el-table-column prop="seq" label="题号" width="60" align="center" />
          <el-table-column label="题型" width="110">
            <template #default="{ row }">
              <el-tag size="small" :type="isObjective(row) ? 'info' : 'warning'">
                {{ questionTypeLabel(row.questionType) }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="题目摘要" min-width="240">
            <template #default="{ row }">{{ row.stem.slice(0, 50) }}{{ row.stem.length > 50 ? '…' : '' }}</template>
          </el-table-column>
          <el-table-column prop="score" label="满分" width="70" align="center" />
          <template v-if="single">
            <el-table-column label="学生作答" min-width="160">
              <template #default="{ row }">
                {{ answerMap[row.questionId]?.studentAnswer || '（未作答）' }}
              </template>
            </el-table-column>
            <el-table-column label="当前得分 / 状态" width="150" align="center">
              <template #default="{ row }">
                <template v-if="answerMap[row.questionId]?.gradeStatus === 'GRADED'">
                  {{ answerMap[row.questionId]?.score ?? 0 }} 分
                </template>
                <el-tag v-else-if="answerMap[row.questionId]?.gradeStatus === 'PENDING'" size="small" type="info">待批改</el-tag>
                <span v-else>-</span>
              </template>
            </el-table-column>
          </template>
        </el-table>

        <div class="gt-footer">
          <span class="ai-model-label"><el-icon><Cpu /></el-icon> AI 批改模型</span>
          <el-select v-model="modelId" class="model-select ai-model-select" placeholder="默认模型（批改）" size="default" style="width: 260px" clearable>
            <el-option v-for="m in models" :key="m.id" :label="m.name" :value="m.id" :title="m.modelId" />
          </el-select>
          <span class="muted">不选择时使用系统默认批改模型</span>
          <div class="gt-actions">
            <el-button @click="close">取消</el-button>
            <el-button type="primary" :disabled="selectedCount === 0" :loading="starting" @click="start">
              开始批改
            </el-button>
          </div>
        </div>
      </template>

      <!-- ====== 阶段二：真实任务进度（复用通用 AI 任务面板） ====== -->
      <template v-else-if="phase === 'running'">
        <AiTaskPanel
          :summary-done="totalDone"
          :summary-total="totalAll"
          unit="题"
          :summary-status-text="runningStatusText"
          :summary-status-type="'warning'"
          :summary-busy="runningStatusText === 'AI 正在处理'"
          :summary-note="runningNote"
          :tasks="runningCards"
          @retry="onPanelRetry"
        >
          <template #footer>
            <el-button @click="close">关闭面板（任务继续后台执行）</el-button>
          </template>
        </AiTaskPanel>
      </template>

      <!-- ====== 阶段三：结果确认 ====== -->
      <template v-else>
        <el-alert type="warning" :closable="false" style="margin-bottom: 14px">
          请核对 AI 批改结果后采用；教师已人工调整过的题目不会自动覆盖（默认不勾选）。
        </el-alert>
        <div v-for="t in tasks" :key="t.id" class="gt-task">
          <div class="gt-task-head">
            <b>{{ t.submission?.studentName }}</b>
            <span class="muted">第 {{ t.submission?.attemptNo }} 次作答</span>
            <el-tag size="small" :type="t.status === 'APPLIED' ? 'success' : 'warning'">
              {{ taskStatusText[t.status] || t.status }}
            </el-tag>
          </div>
          <div
            v-for="it in t.items"
            :key="it.itemId"
            :id="`grade-item-${it.itemId}`"
            class="gt-result-item"
          >
            <el-checkbox
              :model-value="checkedOf(t.id).includes(it.questionId)"
              :disabled="it.itemStatus !== 'DONE' || it.teacherAdjusted || t.status === 'APPLIED'"
              @change="(v: boolean) => toggleApply(t.id, it.questionId, v)"
            >
              第 {{ it.seq }} 题
            </el-checkbox>
            <span class="muted">{{ it.questionType ? questionTypeLabel(it.questionType) : '' }} · 满分 {{ it.maxScore }}</span>
            <template v-if="it.itemStatus === 'DONE'">
              <el-tag size="small" :type="(it.newScore ?? 0) >= (it.currentScore ?? 0) ? 'success' : 'danger'">
                新 {{ it.newScore ?? 0 }} 分
              </el-tag>
              <span class="muted">当前 {{ it.currentScore ?? '-' }} 分</span>
              <span v-if="it.confidence !== null" class="muted">置信度 {{ it.confidence }}</span>
              <el-tag size="small" :type="t.status === 'APPLIED' ? 'success' : 'info'">
                {{ t.status === 'APPLIED' ? '已采用' : '待应用' }}
              </el-tag>
              <el-tag v-if="it.teacherAdjusted" size="small" type="warning">教师已调整（保护）</el-tag>
            </template>
            <el-tag v-else-if="it.itemStatus === 'FAILED'" size="small" type="danger">失败：{{ it.errorMessage }}</el-tag>
            <el-tag v-else-if="it.itemStatus === 'BLOCKED'" size="small" type="danger">
              已拦截（未提交 AI）：{{ it.errorMessage }}
            </el-tag>
            <el-tag v-else-if="it.itemStatus === 'REVIEW'" size="small" type="warning">
              待人工复核：{{ it.errorMessage }}
            </el-tag>
            <el-tag v-else size="small" type="info">{{ statusText[it.itemStatus] || it.itemStatus }}：{{ it.errorMessage }}</el-tag>
            <div v-if="it.analysis" class="gt-analysis">AI 点评：{{ it.analysis }}</div>
          </div>
          <div class="gt-apply-row">
            <el-button
              type="primary" size="small" :loading="applying"
              :disabled="t.status === 'APPLIED' || checkedOf(t.id).length === 0"
              @click="applyTask(t.id)"
            >采用选中成绩（{{ checkedOf(t.id).length }} 题）</el-button>
            <span v-if="t.status === 'APPLIED'" class="muted">成绩已写入并重算总分</span>
          </div>
        </div>
        <div class="gt-footer">
          <el-button @click="close">关闭</el-button>
        </div>
      </template>
    </div>
  </el-drawer>
</template>

<style scoped>
.gt-body {
  padding: 0 4px;
}
.gt-info {
  margin-bottom: 12px;
}
.gt-info-row {
  display: flex;
  gap: 20px;
  margin-bottom: 4px;
}
.gt-tools {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 10px;
}
.gt-selected {
  margin-left: 8px;
  margin-top: 16px;
}
.gt-footer {
  display: flex;
  align-items: center;
  gap: 10px;
}

/* AI 模型选择器醒目化 */
.ai-model-label {
  font-size: 13px;
  font-weight: 600;
  color: var(--el-color-primary);
  white-space: nowrap;
}

.model-select :deep(.el-select__wrapper) {
  background: var(--el-color-primary-light-9);
  border: 1px solid var(--el-color-primary-light-5);
  font-weight: 600;
}
.gt-actions {
  margin-left: auto;
  display: flex;
  gap: 8px;
}
.gt-task {
  border: 1px solid var(--el-border-color-light);
  border-radius: 6px;
  padding: 12px;
  margin-bottom: 14px;
}
.gt-task-head {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 8px;
}
.gt-result-item {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
  padding: 6px 0;
  border-bottom: 1px dashed var(--el-border-color-lighter);
}
.gt-analysis {
  width: 100%;
  color: var(--el-text-color-secondary);
  font-size: 13px;
  line-height: 1.6;
  padding-left: 26px;
}
.gt-apply-row {
  margin-top: 10px;
  display: flex;
  align-items: center;
  gap: 12px;
}
.muted {
  color: var(--el-text-color-secondary);
  font-size: 13px;
}

/* 「查看该题 / 转人工复核」定位高亮 */
.gt-item-highlight {
  background: var(--el-color-warning-light-9);
  transition: background 0.3s;
}
</style>
