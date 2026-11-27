<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  adjustAnswerScore,
  assignmentSubmissions,
  createAssignment,
  deleteAssignment,
  getAssignment,
  getSubmission,
  pageAssignments,
  publishAssignment,
  regradeSubmission,
  updateAssignment
} from '@/api/assignments'
import { myClasses } from '@/api/admin'
import { pagePapers } from '@/api/papers'
import GradeTaskDrawer from './GradeTaskDrawer.vue'
import type { AssignmentForm, AssignmentItem, MyClass, PaperItem, SubmissionDetail, SubmissionItem } from '@/types/api'
import { assignmentStatusLabels, formatDateTime, labelOf, questionTypeLabel, submissionStatusLabels } from '@/utils/format'

const loading = ref(false)
const list = ref<AssignmentItem[]>([])
const total = ref(0)
const classes = ref<MyClass[]>([])
const papers = ref<PaperItem[]>([])
const query = reactive({ page: 1, size: 10, classId: null as number | null, status: '' })

const dialogVisible = ref(false)
const saving = ref(false)
const formRef = ref()
const editingId = ref<number | null>(null)
const form = reactive<AssignmentForm>({
  classId: null,
  paperId: null,
  title: '',
  description: '',
  startAt: '',
  dueAt: '',
  allowLate: false,
  subjectiveGradeMode: 'ON_DEMAND'
})

const gradeModeLabels: Record<string, string> = {
  MANUAL: '教师手动批改',
  ON_DEMAND: '教师选择题目后触发 AI 批改',
  AUTO: '提交后自动 AI 批改'
}

const submissionVisible = ref(false)
const submissionLoading = ref(false)
const submissions = ref<SubmissionItem[]>([])
const submissionTotal = ref(0)
const submissionQuery = reactive({ page: 1, size: 10, status: '', assignmentId: 0 })
const submissionAssignmentTitle = ref('')

// ====== V2.11 教师触发的 AI 批改（题目选择 + 任务进度 + 确认采用） ======
const gradeTaskVisible = ref(false)
const gradeTaskSubmissions = ref<SubmissionItem[]>([])
const selectedSubmissions = ref<SubmissionItem[]>([])

function openGradeTask(rows: SubmissionItem[]) {
  if (!rows.length) {
    ElMessage.warning('请先选择提交记录')
    return
  }
  gradeTaskSubmissions.value = rows
  gradeTaskVisible.value = true
}

function onSubmissionSelectionChange(rows: SubmissionItem[]) {
  selectedSubmissions.value = rows
}

async function onGradeTaskApplied() {
  await loadSubmissions()
  if (detailVisible.value && detail.value) {
    await loadDetail(detail.value.id)
  }
}

// ====== V2.11 M4：批改详情可视化 + 人工调整得分 ======
const detailVisible = ref(false)
const detailLoading = ref(false)
const detail = ref<SubmissionDetail | null>(null)
const detailStudentName = ref('')
const adjustVisible = ref(false)
const adjustSaving = ref(false)
const regrading = ref(false)
const adjustForm = reactive({ answerId: 0, seq: 0, maxScore: 0, score: 0, comment: '' })

async function openDetail(row: SubmissionItem) {
  detailStudentName.value = row.studentName
  detailVisible.value = true
  await loadDetail(row.id)
}

async function loadDetail(submissionId: number) {
  detailLoading.value = true
  try {
    detail.value = await getSubmission(submissionId)
  } finally {
    detailLoading.value = false
  }
}

function openAdjust(item: SubmissionDetail['items'][number]) {
  adjustForm.answerId = item.answerId
  adjustForm.seq = item.seq
  adjustForm.maxScore = item.maxScore
  adjustForm.score = item.reviewedScore ?? item.score ?? 0
  adjustForm.comment = item.reviewedComment ?? ''
  adjustVisible.value = true
}

async function saveAdjust() {
  if (!detail.value) return
  adjustSaving.value = true
  try {
    await adjustAnswerScore(detail.value.id, adjustForm.answerId, adjustForm.score, adjustForm.comment || undefined)
    ElMessage.success('已调整得分并重算总分')
    adjustVisible.value = false
    await loadDetail(detail.value.id)
    await loadSubmissions()
  } finally {
    adjustSaving.value = false
  }
}

async function regradeDetail() {
  if (!detail.value) return
  try {
    await ElMessageBox.confirm('将重新运行 AI 批改，并清除人工调整分（以 AI 结果为准）。继续？', '重新批改', { type: 'warning' })
  } catch {
    return
  }
  regrading.value = true
  try {
    await regradeSubmission(detail.value.id)
    ElMessage.success('已提交重新批改，请稍后刷新查看结果')
    detailVisible.value = false
  } finally {
    regrading.value = false
  }
}

const rules = {
  classId: [{ required: true, message: '请选择班级', trigger: 'change' }],
  paperId: [{ required: true, message: '请选择试卷', trigger: 'change' }],
  title: [{ required: true, message: '请输入作业标题', trigger: 'blur' }]
}

async function load() {
  loading.value = true
  try {
    const data = await pageAssignments({
      page: query.page,
      size: query.size,
      classId: query.classId || undefined,
      status: query.status || undefined
    })
    list.value = data.list
    total.value = data.total
  } finally {
    loading.value = false
  }
}

function openCreate() {
  editingId.value = null
  Object.assign(form, {
    classId: classes.value[0]?.id || null,
    paperId: null,
    title: '',
    description: '',
    startAt: '',
    dueAt: '',
    allowLate: false,
    subjectiveGradeMode: 'ON_DEMAND'
  })
  dialogVisible.value = true
}

async function openEdit(row: AssignmentItem) {
  editingId.value = row.id
  // 编辑时读取作业详情以回显主观题批改方式
  let mode = 'AUTO'
  try {
    const detail = await getAssignment(row.id)
    mode = detail.subjectiveGradeMode || 'AUTO'
  } catch {
    mode = 'AUTO'
  }
  Object.assign(form, {
    classId: row.classId,
    paperId: row.paperId,
    title: row.title,
    description: '',
    startAt: row.startAt || '',
    dueAt: row.dueAt || '',
    allowLate: row.allowLate === 1,
    subjectiveGradeMode: mode
  })
  dialogVisible.value = true
}

async function save() {
  await formRef.value.validate()
  saving.value = true
  try {
    const payload: AssignmentForm = {
      ...form,
      startAt: form.startAt || undefined,
      dueAt: form.dueAt || undefined
    }
    if (editingId.value) {
      await updateAssignment(editingId.value, payload)
      ElMessage.success('作业已更新')
    } else {
      await createAssignment(payload)
      ElMessage.success('作业已创建（草稿），请发布后学生可见')
    }
    dialogVisible.value = false
    await load()
  } finally {
    saving.value = false
  }
}

async function publish(row: AssignmentItem) {
  await ElMessageBox.confirm(`确认发布作业「${row.title}」？发布后将生成题目快照并对学生可见。`, '发布确认', {
    type: 'warning'
  })
  await publishAssignment(row.id)
  ElMessage.success('已发布')
  await load()
}

async function remove(row: AssignmentItem) {
  await ElMessageBox.confirm(`确认删除作业「${row.title}」？仅草稿可删除。`, '删除确认', { type: 'warning' })
  await deleteAssignment(row.id)
  ElMessage.success('已删除')
  await load()
}

async function openSubmissions(row: AssignmentItem) {
  submissionQuery.assignmentId = row.id
  submissionQuery.page = 1
  submissionQuery.status = ''
  submissionAssignmentTitle.value = row.title
  submissionVisible.value = true
  await loadSubmissions()
}

async function loadSubmissions() {
  submissionLoading.value = true
  try {
    const data = await assignmentSubmissions(submissionQuery.assignmentId, {
      page: submissionQuery.page,
      size: submissionQuery.size,
      status: submissionQuery.status || undefined
    })
    submissions.value = data.list
    submissionTotal.value = data.total
  } finally {
    submissionLoading.value = false
  }
}

onMounted(async () => {
  const [classList, paperPage] = await Promise.all([myClasses(), pagePapers({ page: 1, size: 100 })])
  classes.value = classList
  papers.value = paperPage.list
  await load()
})
</script>

<template>
  <div class="page">
    <h2 class="page-title">作业布置</h2>

    <div class="panel">
      <div class="filters">
        <el-select v-model="query.classId" placeholder="全部班级" clearable>
          <el-option v-for="item in classes" :key="item.id" :label="item.name" :value="item.id" />
        </el-select>
        <el-select v-model="query.status" placeholder="全部状态" clearable>
          <el-option label="草稿" value="DRAFT" />
          <el-option label="已发布" value="PUBLISHED" />
          <el-option label="已关闭" value="CLOSED" />
        </el-select>
        <el-button type="primary" @click="query.page = 1; load()">查询</el-button>
        <el-button @click="openCreate">布置作业</el-button>
      </div>

      <el-table v-loading="loading" :data="list" empty-text="暂无作业">
        <el-table-column prop="title" label="作业标题" min-width="200" />
        <el-table-column prop="className" label="班级" width="140" />
        <el-table-column prop="paperId" label="试卷 ID" width="90" />
        <el-table-column prop="questionCount" label="题目数" width="90" />
        <el-table-column prop="submissionCount" label="提交数" width="90" />
        <el-table-column label="截止时间" width="170">
          <template #default="{ row }">{{ formatDateTime(row.dueAt) }}</template>
        </el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="row.status === 'PUBLISHED' ? 'success' : row.status === 'CLOSED' ? 'info' : 'warning'" size="small">
              {{ labelOf(assignmentStatusLabels, row.status) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="260" fixed="right">
          <template #default="{ row }">
            <el-button v-if="row.status === 'DRAFT'" link type="success" @click="publish(row)">发布</el-button>
            <el-button v-if="row.status === 'DRAFT'" link type="primary" @click="openEdit(row)">编辑</el-button>
            <el-button link type="primary" @click="openSubmissions(row)">提交列表</el-button>
            <el-button v-if="row.status === 'DRAFT'" link type="danger" @click="remove(row)">删除</el-button>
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

    <el-dialog v-model="dialogVisible" :title="editingId ? '编辑作业' : '布置作业'" width="620px" destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="100px">
        <el-form-item label="班级" prop="classId">
          <el-select v-model="form.classId" style="width: 100%">
            <el-option v-for="item in classes" :key="item.id" :label="item.name" :value="item.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="试卷" prop="paperId">
          <el-select v-model="form.paperId" filterable placeholder="请选择试卷" style="width: 100%">
            <el-option v-for="item in papers" :key="item.id" :label="`${item.name}（${item.questionCount} 题）`" :value="item.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="标题" prop="title">
          <el-input v-model="form.title" placeholder="请输入作业标题" />
        </el-form-item>
        <el-form-item label="作业说明">
          <el-input v-model="form.description" type="textarea" :rows="3" />
        </el-form-item>
        <el-form-item label="开始时间">
          <el-date-picker
            v-model="form.startAt"
            type="datetime"
            value-format="YYYY-MM-DDTHH:mm:ss"
            placeholder="可留空"
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item label="截止时间">
          <el-date-picker
            v-model="form.dueAt"
            type="datetime"
            value-format="YYYY-MM-DDTHH:mm:ss"
            placeholder="可留空"
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item label="允许逾期">
          <el-switch v-model="form.allowLate" />
        </el-form-item>
        <el-form-item label="批改方式">
          <el-select v-model="form.subjectiveGradeMode" style="width: 100%">
            <el-option
              v-for="(label, value) in gradeModeLabels"
              :key="value"
              :label="label"
              :value="value"
            />
          </el-select>
          <div class="muted" style="font-size: 12px; line-height: 1.6">
            客观题（单选/多选/判断）始终自动规则判分，不消耗大模型调用；此设置仅控制主观题的 AI 批改时机。
          </div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="submissionVisible" title="提交列表" width="860px" destroy-on-close>
      <div class="filters">
        <el-select v-model="submissionQuery.status" placeholder="全部状态" clearable>
          <el-option label="作答中" value="DRAFT" />
          <el-option label="已提交" value="SUBMITTED" />
          <el-option label="AI 批改中" value="GRADING" />
          <el-option label="已批改" value="GRADED" />
        </el-select>
        <el-button type="primary" @click="submissionQuery.page = 1; loadSubmissions()">查询</el-button>
        <el-button type="success" :disabled="!selectedSubmissions.length" @click="openGradeTask(selectedSubmissions)">
          批量 AI 批改{{ selectedSubmissions.length ? `（${selectedSubmissions.length} 份）` : '' }}
        </el-button>
      </div>
      <el-table
        v-loading="submissionLoading"
        :data="submissions"
        empty-text="暂无提交"
        @selection-change="onSubmissionSelectionChange"
      >
        <el-table-column
          type="selection"
          width="45"
          :selectable="(row: SubmissionItem) => row.status !== 'DRAFT' && row.status !== 'GRADING'"
        />
        <el-table-column prop="studentName" label="学生" width="120" />
        <el-table-column prop="attemptNo" label="作答次数" width="90" />
        <el-table-column label="状态" width="100">
          <template #default="{ row }">{{ labelOf(submissionStatusLabels, row.status) }}</template>
        </el-table-column>
        <el-table-column label="得分" width="100">
          <template #default="{ row }">{{ row.totalScore ?? '-' }}</template>
        </el-table-column>
        <el-table-column label="提交时间" width="170">
          <template #default="{ row }">{{ formatDateTime(row.submittedAt) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="210" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openDetail(row)">批改详情</el-button>
            <el-button
              v-if="row.status !== 'DRAFT'"
              link
              type="success"
              @click="openGradeTask([row])"
            >{{ row.status === 'GRADED' ? 'AI 重新批改' : 'AI 批改' }}</el-button>
          </template>
        </el-table-column>
      </el-table>
      <div class="table-footer">
        <el-pagination
          v-model:current-page="submissionQuery.page"
          v-model:page-size="submissionQuery.size"
          :total="submissionTotal"
          layout="total, prev, pager, next"
          @current-change="loadSubmissions"
        />
      </div>
    </el-dialog>

    <!-- V2.11 M4：批改详情（AI 批改流程可视化 + 人工调整得分） -->
    <el-dialog v-model="detailVisible" title="批改详情" width="920px" destroy-on-close>
      <div v-loading="detailLoading">
        <template v-if="detail">
          <div class="detail-summary">
            <span>学生：{{ detailStudentName }}</span>
            <span>状态：{{ labelOf(submissionStatusLabels, detail.status) }}</span>
            <span>总分：{{ detail.totalScore ?? 0 }} / {{ detail.maxScore }}<template v-if="detail.items.some(it => it.gradeStatus === 'PENDING')">（暂计，有待批题目）</template></span>
            <el-button
              v-if="detail.status === 'GRADED'"
              size="small"
              type="warning"
              :loading="regrading"
              @click="regradeDetail"
            >重新批改</el-button>
          </div>
          <div v-for="item in detail.items" :key="item.answerId" class="detail-item">
            <div class="detail-question">
              {{ item.seq }}. {{ questionTypeLabel(item.questionType) }}（{{ item.maxScore }} 分）
              <span v-if="item.confidence !== null" class="muted">置信度 {{ item.confidence }}</span>
            </div>
            <div class="detail-stem">{{ item.stem }}</div>
            <div class="detail-answer">学生作答：{{ item.studentAnswer || '（未作答）' }}</div>
            <div class="detail-answer muted">参考答案：{{ item.answer || '-' }}</div>
            <div class="detail-score">
              AI 得分：{{ item.score ?? 0 }} / {{ item.maxScore }}
              <template v-if="item.reviewedScore !== null && item.reviewedScore !== undefined">
                <el-tag type="warning" size="small" style="margin-left: 8px">
                  人工调整为 {{ item.reviewedScore }}
                </el-tag>
                <span v-if="item.reviewedComment" class="muted">（{{ item.reviewedComment }}）</span>
              </template>
              <el-button
                v-if="detail.status === 'GRADED'"
                link
                type="primary"
                size="small"
                style="margin-left: 12px"
                @click="openAdjust(item)"
              >调整得分</el-button>
            </div>
            <div v-if="item.aiAnalysis" class="detail-ai">AI 点评：{{ item.aiAnalysis }}</div>
          </div>
        </template>
      </div>
    </el-dialog>

    <!-- 人工调整得分 -->
    <el-dialog v-model="adjustVisible" :title="`调整第 ${adjustForm.seq} 题得分`" width="420px" destroy-on-close>
      <el-form label-width="90px">
        <el-form-item label="调整得分">
          <el-input-number v-model="adjustForm.score" :min="0" :max="adjustForm.maxScore" :step="0.5" />
          <span class="muted" style="margin-left: 8px">满分 {{ adjustForm.maxScore }}</span>
        </el-form-item>
        <el-form-item label="调整说明">
          <el-input v-model="adjustForm.comment" type="textarea" :rows="2" placeholder="选填" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="adjustVisible = false">取消</el-button>
        <el-button type="primary" :loading="adjustSaving" @click="saveAdjust">确定</el-button>
      </template>
    </el-dialog>

    <!-- V2.11：教师触发的 AI 批改（题目选择 → 任务进度 → 结果采用） -->
    <GradeTaskDrawer
      v-model="gradeTaskVisible"
      :assignment-id="submissionQuery.assignmentId"
      :assignment-title="submissionAssignmentTitle"
      :submissions="gradeTaskSubmissions"
      @applied="onGradeTaskApplied"
    />
  </div>
</template>

<style scoped>
.detail-summary {
  display: flex;
  align-items: center;
  gap: 24px;
  margin-bottom: 14px;
  padding: 10px 12px;
  background: var(--el-fill-color-light);
  border-radius: 6px;
}

.detail-item {
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
  padding: 12px;
  margin-bottom: 12px;
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.detail-question {
  font-weight: 600;
}

.detail-stem {
  line-height: 1.7;
}

.detail-answer {
  line-height: 1.7;
}

.detail-score {
  display: flex;
  align-items: center;
}

.detail-ai {
  color: var(--el-text-color-secondary);
  line-height: 1.7;
}

.muted {
  color: var(--el-text-color-secondary);
}
</style>
