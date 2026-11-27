<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  createPaper,
  deletePaper,
  pagePapers,
  previewPaper
} from '@/api/papers'
import type { PaperForm, PaperItem, PaperPreview } from '@/types/api'
import { paperStatusOptions, subjects } from '@/utils/constants'
import { formatDateTime } from '@/utils/format'

const router = useRouter()
const loading = ref(false)
const list = ref<PaperItem[]>([])
const total = ref(0)
const query = reactive({ page: 1, size: 10, subject: '', status: '', keyword: '' })

const dialogVisible = ref(false)
const saving = ref(false)
const formRef = ref()
const form = reactive<PaperForm>({ name: '', subject: '', status: 'DRAFT' })

const previewVisible = ref(false)
const previewData = ref<PaperPreview | null>(null)

const rules = {
  name: [{ required: true, message: '请输入试卷名称', trigger: 'blur' }],
  subject: [{ required: true, message: '请选择学科', trigger: 'change' }]
}

async function load() {
  loading.value = true
  try {
    const data = await pagePapers({
      page: query.page,
      size: query.size,
      subject: query.subject || undefined,
      status: query.status || undefined,
      keyword: query.keyword || undefined
    })
    list.value = data.list
    total.value = data.total
  } finally {
    loading.value = false
  }
}

function openCreate() {
  Object.assign(form, { name: '', subject: '', status: 'DRAFT' })
  dialogVisible.value = true
}

async function save() {
  await formRef.value.validate()
  saving.value = true
  try {
    const result = await createPaper(form)
    ElMessage.success('试卷已创建，请继续组卷')
    dialogVisible.value = false
    await load()
    router.push(`/teacher/papers/${result.id}`)
  } finally {
    saving.value = false
  }
}

async function remove(row: PaperItem) {
  await ElMessageBox.confirm(`确认删除试卷「${row.name}」？`, '删除确认', { type: 'warning' })
  await deletePaper(row.id)
  ElMessage.success('已删除')
  await load()
}

async function openPreview(row: PaperItem) {
  previewData.value = await previewPaper(row.id)
  previewVisible.value = true
}

onMounted(load)
</script>

<template>
  <div class="page">
    <h2 class="page-title">试卷组装</h2>

    <div class="panel">
      <div class="filters">
        <el-input v-model="query.keyword" placeholder="试卷名称" clearable />
        <el-select v-model="query.subject" placeholder="学科" clearable>
          <el-option v-for="item in subjects" :key="item" :label="item" :value="item" />
        </el-select>
        <el-select v-model="query.status" placeholder="状态" clearable>
          <el-option v-for="item in paperStatusOptions" :key="item.value" :label="item.label" :value="item.value" />
        </el-select>
        <el-button type="primary" @click="query.page = 1; load()">查询</el-button>
        <el-button @click="openCreate">新建试卷</el-button>
      </div>

      <el-table v-loading="loading" :data="list" empty-text="暂无试卷">
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column prop="name" label="试卷名称" min-width="220" />
        <el-table-column prop="subject" label="学科" width="90" />
        <el-table-column prop="questionCount" label="题目数" width="90" />
        <el-table-column prop="totalScore" label="总分" width="90" />
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="row.status === 'PUBLISHED' ? 'success' : row.status === 'ARCHIVED' ? 'info' : 'warning'" size="small">
              {{ row.status }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="创建时间" width="170">
          <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="220" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="router.push(`/teacher/papers/${row.id}`)">组卷</el-button>
            <el-button link type="primary" @click="openPreview(row)">预览</el-button>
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

    <el-dialog v-model="dialogVisible" title="新建试卷" width="520px" destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="90px">
        <el-form-item label="名称" prop="name">
          <el-input v-model="form.name" placeholder="请输入试卷名称" />
        </el-form-item>
        <el-form-item label="学科" prop="subject">
          <el-select v-model="form.subject" style="width: 100%">
            <el-option v-for="item in subjects" :key="item" :label="item" :value="item" />
          </el-select>
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="form.status" style="width: 100%">
            <el-option v-for="item in paperStatusOptions" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">创建</el-button>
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
