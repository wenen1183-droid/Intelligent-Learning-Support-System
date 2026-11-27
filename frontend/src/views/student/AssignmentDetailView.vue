<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  createSubmission,
  getAssignment,
  getSubmission,
  saveAnswers,
  submitAnswers,
  type AnswerPayload
} from '@/api/assignments'
import type { AssignmentDetail, SubmissionDetail } from '@/types/api'
import {
  assignmentStatusLabels,
  formatDateTime,
  labelOf,
  questionTypeLabel,
  submissionStatusLabels
} from '@/utils/format'

const route = useRoute()
const router = useRouter()
const assignmentId = Number(route.params.id)
const detail = ref<AssignmentDetail | null>(null)
const submission = ref<SubmissionDetail | null>(null)
const loading = ref(false)
const saving = ref(false)
const answers = reactive<Record<number, string>>({})
const multiple = reactive<Record<number, string[]>>({})

const editable = computed(() => submission.value?.status === 'DRAFT')
/** V2.11：教师选择/手动批改模式下，主观题提交后等待教师触发，存在未批题时总分显示"暂计" */
const hasPendingItems = computed(() =>
  submission.value?.items.some(it => it.gradeStatus === 'PENDING') ?? false
)
const canStart = computed(() => detail.value && !detail.value.submission)
const isObjective = (type: string) => ['SINGLE_CHOICE', 'MULTIPLE_CHOICE', 'TRUE_FALSE'].includes(type)

function syncAnswers() {
  Object.keys(answers).forEach((key) => delete answers[Number(key)])
  Object.keys(multiple).forEach((key) => delete multiple[Number(key)])
  submission.value?.items.forEach((item) => {
    if (item.questionType === 'MULTIPLE_CHOICE') {
      multiple[item.questionId] = item.studentAnswer ? item.studentAnswer.split(/[,，;；、\s]+/).filter(Boolean) : []
    } else {
      answers[item.questionId] = item.studentAnswer || ''
    }
  })
}

async function load() {
  loading.value = true
  try {
    detail.value = await getAssignment(assignmentId)
    const brief = detail.value.submission
    if (brief) {
      submission.value = await getSubmission(brief.submissionId)
      syncAnswers()
    } else {
      submission.value = null
    }
  } finally {
    loading.value = false
  }
}

async function start() {
  await createSubmission(assignmentId)
  ElMessage.success('已创建作答草稿')
  await load()
}

function buildPayload(): AnswerPayload[] {
  if (!submission.value) return []
  return submission.value.items.map((item) => ({
    questionId: item.questionId,
    answerType: isObjective(item.questionType) ? 'OPTION' : 'TEXT',
    studentAnswer:
      item.questionType === 'MULTIPLE_CHOICE'
        ? (multiple[item.questionId] || []).join(',')
        : (answers[item.questionId] || '').trim()
  }))
}

async function saveDraft() {
  if (!submission.value) return
  saving.value = true
  try {
    await saveAnswers(submission.value.id, buildPayload())
    ElMessage.success('草稿已保存')
    await load()
  } finally {
    saving.value = false
  }
}

async function submitAll() {
  if (!submission.value) return
  await ElMessageBox.confirm('提交后将进入自动批改，且不能再次修改本次作答，确认提交？', '提交确认', {
    type: 'warning'
  })
  saving.value = true
  try {
    await submitAnswers(submission.value.id, buildPayload())
    ElMessage.success('提交成功，系统正在批改')
    await load()
  } finally {
    saving.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="page">
    <div class="back">
      <el-button link type="primary" @click="router.push('/student/assignments')">返回作业列表</el-button>
    </div>

    <div v-loading="loading">
      <div class="panel" v-if="detail">
        <div class="assignment-head">
          <h2 class="page-title" style="margin-bottom: 8px">{{ detail.title }}</h2>
          <el-tag :type="detail.status === 'PUBLISHED' ? 'success' : 'info'">
            {{ labelOf(assignmentStatusLabels, detail.status) }}
          </el-tag>
        </div>
        <div class="meta">
          <span>班级：{{ detail.className }}</span>
          <span>开始：{{ formatDateTime(detail.startAt) }}</span>
          <span>截止：{{ formatDateTime(detail.dueAt) }}</span>
          <span>允许逾期：{{ detail.allowLate ? '是' : '否' }}</span>
        </div>
        <div v-if="detail.description" class="description">{{ detail.description }}</div>
      </div>

      <div class="panel" v-if="detail && canStart">
        <el-alert
          title="尚未开始作答，点击下方按钮创建作答草稿。"
          type="info"
          :closable="false"
          show-icon
          style="margin-bottom: 16px"
        />
        <el-button type="primary" @click="start">开始作答</el-button>
      </div>

      <div class="panel" v-if="submission">
        <div class="submission-head">
          <span>
            第 {{ submission.attemptNo }} 次作答 ·
            {{ labelOf(submissionStatusLabels, submission.status) }}
          </span>
          <span v-if="submission.status !== 'DRAFT'" class="score">
            {{ hasPendingItems ? '暂计得分' : '得分' }}：{{ submission.totalScore ?? '-' }} / {{ submission.maxScore }}
            <span v-if="hasPendingItems" class="muted pending-tip">（还有题目待教师批改）</span>
          </span>
        </div>

        <div class="question-block" v-for="item in submission.items" :key="item.questionId">
          <div class="question-title">
            {{ item.seq }}. {{ questionTypeLabel(item.questionType) }}
            <span class="muted">（{{ item.maxScore }} 分）</span>
          </div>
          <div class="stem">{{ item.stem }}</div>
          <div v-if="item.options?.length" class="options">
            <div v-for="option in item.options" :key="option.key" class="option-line">
              {{ option.key }}. {{ option.content }}
            </div>
          </div>

          <template v-if="editable">
            <el-radio-group
              v-if="item.questionType === 'SINGLE_CHOICE' && item.options?.length"
              v-model="answers[item.questionId]"
            >
              <el-radio v-for="option in item.options" :key="option.key" :value="option.key">
                {{ option.key }}
              </el-radio>
            </el-radio-group>
            <el-checkbox-group
              v-else-if="item.questionType === 'MULTIPLE_CHOICE' && item.options?.length"
              v-model="multiple[item.questionId]"
            >
              <el-checkbox v-for="option in item.options" :key="option.key" :value="option.key">
                {{ option.key }}
              </el-checkbox>
            </el-checkbox-group>
            <el-radio-group
              v-else-if="item.questionType === 'TRUE_FALSE'"
              v-model="answers[item.questionId]"
            >
              <el-radio value="正确">正确</el-radio>
              <el-radio value="错误">错误</el-radio>
            </el-radio-group>
            <el-input
              v-else
              v-model="answers[item.questionId]"
              type="textarea"
              :rows="3"
              placeholder="请输入你的答案"
            />
          </template>

          <template v-else>
            <div class="answer-line">我的答案：{{ item.studentAnswer || '未作答' }}</div>
            <div class="answer-line" v-if="item.score !== null && item.score !== undefined">
              得分：{{ item.score }} / {{ item.maxScore }}
            </div>
            <div class="answer-line pending-tip" v-else-if="item.gradeStatus === 'PENDING'">
              待教师批改
            </div>
            <div class="answer-line" v-if="item.aiAnalysis">AI 点评：{{ item.aiAnalysis }}</div>
          </template>
        </div>

        <div v-if="editable" class="actions">
          <el-button :loading="saving" @click="saveDraft">保存草稿</el-button>
          <el-button type="primary" :loading="saving" @click="submitAll">提交作业</el-button>
        </div>
        <div v-else-if="submission.status === 'GRADING'" class="actions">
          <el-alert title="作业已提交，系统正在批改，请稍后刷新查看结果。" type="info" :closable="false" />
          <el-button style="margin-top: 12px" @click="load">刷新状态</el-button>
        </div>
      </div>

      <el-empty v-if="!loading && detail && !submission && !canStart" description="暂无作答记录" />
    </div>
  </div>
</template>

<style scoped>
.back {
  margin-bottom: 12px;
}

.assignment-head {
  display: flex;
  align-items: center;
  gap: 12px;
}

.meta {
  display: flex;
  flex-wrap: wrap;
  gap: 20px;
  color: #606266;
  font-size: 13px;
}

.description {
  margin-top: 12px;
  padding: 12px;
  background: #f8f9fa;
  border-radius: 6px;
  white-space: pre-wrap;
  color: #606266;
}

.submission-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  font-weight: 600;
  margin-bottom: 8px;
}

.score {
  color: #409eff;
}

.pending-tip {
  color: var(--el-text-color-secondary);
  font-size: 13px;
}

.question-title {
  font-weight: 600;
  margin-bottom: 8px;
}

.options {
  margin: 8px 0 12px;
  color: #606266;
}

.answer-line {
  margin-top: 8px;
  color: #606266;
  white-space: pre-wrap;
}

.actions {
  margin-top: 16px;
}
</style>
