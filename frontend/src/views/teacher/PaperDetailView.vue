<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { getPaper, previewPaper, setPaperQuestions, updatePaper } from '@/api/papers'
import { pageQuestions } from '@/api/questions'
import type { PaperDetail, PaperPreview, QuestionItem } from '@/types/api'
import { paperStatusOptions, subjects } from '@/utils/constants'
import { difficultyLabel, questionTypeLabel } from '@/utils/format'

interface AssemblyRow {
  questionId: number
  seq: number
  score: number
  questionType: string
  stem: string
  difficulty: number
}

const route = useRoute()
const router = useRouter()
const paperId = Number(route.params.id)
const loading = ref(false)
const saving = ref(false)
const detail = ref<PaperDetail | null>(null)
const rows = ref<AssemblyRow[]>([])
const form = reactive({ name: '', subject: '', status: 'DRAFT' })

const addVisible = ref(false)
const addLoading = ref(false)
const addList = ref<QuestionItem[]>([])
const addQuery = reactive({ page: 1, size: 10, keyword: '' })
const addTotal = ref(0)

const previewVisible = ref(false)
const previewData = ref<PaperPreview | null>(null)

async function load() {
  loading.value = true
  try {
    const data = await getPaper(paperId)
    detail.value = data
    Object.assign(form, { name: data.name, subject: data.subject, status: data.status })
    rows.value = data.items.map((item) => ({
      questionId: item.questionId,
      seq: item.seq,
      score: Number(item.score),
      questionType: item.questionType,
      stem: item.stem,
      difficulty: item.difficulty
    }))
  } finally {
    loading.value = false
  }
}

async function saveBase() {
  saving.value = true
  try {
    await updatePaper(paperId, form)
    ElMessage.success('试卷信息已保存')
    await load()
  } finally {
    saving.value = false
  }
}

async function loadQuestions() {
  addLoading.value = true
  try {
    const data = await pageQuestions({
      page: addQuery.page,
      size: addQuery.size,
      subject: form.subject || undefined,
      keyword: addQuery.keyword || undefined,
      reviewStatus: 'APPROVED'
    })
    addList.value = data.list
    addTotal.value = data.total
  } finally {
    addLoading.value = false
  }
}

function openAdd() {
  addVisible.value = true
  addQuery.page = 1
  loadQuestions()
}

function alreadyAdded(id: number) {
  return rows.value.some((row) => row.questionId === id)
}

function addQuestion(item: QuestionItem) {
  if (alreadyAdded(item.id)) {
    ElMessage.warning('该题已在试卷中')
    return
  }
  rows.value.push({
    questionId: item.id,
    seq: rows.value.length + 1,
    score: 5,
    questionType: item.questionType,
    stem: item.stem,
    difficulty: item.difficulty
  })
}

function removeRow(index: number) {
  rows.value.splice(index, 1)
}

function renumber() {
  rows.value.sort((a, b) => a.seq - b.seq)
  rows.value.forEach((row, index) => {
    row.seq = index + 1
  })
}

async function saveAssembly() {
  if (!rows.value.length) {
    ElMessage.warning('请先添加题目')
    return
  }
  renumber()
  saving.value = true
  try {
    await setPaperQuestions(
      paperId,
      rows.value.map((row) => ({ questionId: row.questionId, seq: row.seq, score: row.score }))
    )
    ElMessage.success('组卷已保存')
    await load()
  } finally {
    saving.value = false
  }
}

async function openPreview() {
  previewData.value = await previewPaper(paperId)
  previewVisible.value = true
}

onMounted(load)
</script>

<template>
  <div class="page" v-loading="loading">
    <div class="back">
      <el-button link type="primary" @click="router.push('/teacher/papers')">返回试卷列表</el-button>
    </div>

    <div class="panel" v-if="detail">
      <h2 class="page-title">组卷编辑 · {{ detail.name }}</h2>
      <el-form :model="form" inline>
        <el-form-item label="名称">
          <el-input v-model="form.name" style="width: 240px" />
        </el-form-item>
        <el-form-item label="学科">
          <el-select v-model="form.subject" style="width: 120px">
            <el-option v-for="item in subjects" :key="item" :label="item" :value="item" />
          </el-select>
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="form.status" style="width: 130px">
            <el-option v-for="item in paperStatusOptions" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="saving" @click="saveBase">保存信息</el-button>
          <el-button @click="openPreview">预览校验</el-button>
        </el-form-item>
      </el-form>
    </div>

    <div class="panel">
      <div class="panel-head">
        <span>试题列表（共 {{ rows.length }} 题）</span>
        <div>
          <el-button @click="openAdd">添加试题</el-button>
          <el-button type="primary" :loading="saving" @click="saveAssembly">保存组卷</el-button>
        </div>
      </div>

      <el-table :data="rows" empty-text="暂无试题，请点击添加试题">
        <el-table-column label="题序" width="110">
          <template #default="{ row }">
            <el-input-number v-model="row.seq" :min="1" :max="200" size="small" controls-position="right" />
          </template>
        </el-table-column>
        <el-table-column label="题型" width="120">
          <template #default="{ row }">{{ questionTypeLabel(row.questionType) }}</template>
        </el-table-column>
        <el-table-column prop="stem" label="题干" min-width="300" show-overflow-tooltip />
        <el-table-column label="难度" width="90">
          <template #default="{ row }">{{ difficultyLabel(row.difficulty) }}</template>
        </el-table-column>
        <el-table-column label="分值" width="130">
          <template #default="{ row }">
            <el-input-number v-model="row.score" :min="0.5" :max="100" :step="0.5" size="small" controls-position="right" />
          </template>
        </el-table-column>
        <el-table-column label="操作" width="90">
          <template #default="{ $index }">
            <el-button link type="danger" @click="removeRow($index)">移除</el-button>
          </template>
        </el-table-column>
      </el-table>
      <div class="muted" style="margin-top: 12px">
        保存时系统会按题序重新排序，并校验总分；总分由各题分值计算。
      </div>
    </div>

    <el-dialog v-model="addVisible" title="从题库添加试题" width="860px" destroy-on-close>
      <div class="filters">
        <el-input v-model="addQuery.keyword" placeholder="题干关键词" clearable />
        <el-button type="primary" @click="addQuery.page = 1; loadQuestions()">查询</el-button>
      </div>
      <el-table v-loading="addLoading" :data="addList" size="small" empty-text="暂无可用试题">
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column label="题型" width="110">
          <template #default="{ row }">{{ questionTypeLabel(row.questionType) }}</template>
        </el-table-column>
        <el-table-column prop="stem" label="题干" min-width="300" show-overflow-tooltip />
        <el-table-column label="难度" width="90">
          <template #default="{ row }">{{ difficultyLabel(row.difficulty) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="100">
          <template #default="{ row }">
            <el-button link type="primary" :disabled="alreadyAdded(row.id)" @click="addQuestion(row)">
              {{ alreadyAdded(row.id) ? '已添加' : '添加' }}
            </el-button>
          </template>
        </el-table-column>
      </el-table>
      <div class="table-footer">
        <el-pagination
          v-model:current-page="addQuery.page"
          v-model:page-size="addQuery.size"
          :total="addTotal"
          layout="total, prev, pager, next"
          @current-change="loadQuestions"
        />
      </div>
      <template #footer>
        <el-button type="primary" @click="addVisible = false">完成</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="previewVisible" title="组卷预览" width="800px" destroy-on-close>
      <template v-if="previewData">
        <el-alert
          :title="previewData.valid ? '组卷校验通过' : '组卷校验未通过'"
          :type="previewData.valid ? 'success' : 'warning'"
          :closable="false"
          show-icon
          style="margin-bottom: 12px"
        />
        <div class="muted" style="margin-bottom: 12px">
          存储总分：{{ previewData.storedTotalScore }}，计算总分：{{ previewData.computedTotalScore }}，
          题目数：{{ previewData.questionCount }}
        </div>
        <el-alert
          v-for="(warning, index) in previewData.warnings"
          :key="index"
          :title="warning"
          type="warning"
          :closable="false"
          style="margin-bottom: 8px"
        />
        <el-table :data="previewData.items" size="small">
          <el-table-column prop="seq" label="题序" width="70" />
          <el-table-column prop="stem" label="题干" min-width="300" show-overflow-tooltip />
          <el-table-column prop="score" label="分值" width="80" />
        </el-table>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.back {
  margin-bottom: 12px;
}

.panel-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 12px;
  font-weight: 600;
}
</style>
