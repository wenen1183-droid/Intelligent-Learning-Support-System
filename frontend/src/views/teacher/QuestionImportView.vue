<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, type UploadInstance, type UploadRequestOptions } from 'element-plus'
import {
  confirmImport,
  importPreview,
  importTask,
  updateImportItem,
  uploadImport
} from '@/api/questions'
import { knowledgeTree } from '@/api/knowledge'
import type { ImportItem, ImportItemForm, ImportTask, KnowledgeNode } from '@/types/api'
import { difficultyOptions, questionTypeOptions } from '@/utils/constants'
import { flattenKnowledge } from '@/utils/knowledge'
import { difficultyLabel, formatDateTime, labelOf, questionTypeLabel, reviewStatusLabels } from '@/utils/format'
import AiSecurityPanel from '@/components/ai/AiSecurityPanel.vue'
import { notifySecurityChecks, showSecurityErrorDialog } from '@/composables/useSecurityNotice'
import { ApiError } from '@/api/request'

const task = ref<ImportTask | null>(null)
const preview = ref<ImportItem[]>([])
const total = ref(0)
const page = ref(1)
const size = ref(10)
const uploading = ref(false)
const tree = ref<KnowledgeNode[]>([])
const selectedRows = ref<ImportItem[]>([])
const uploadRef = ref<UploadInstance>()
let timer: number | undefined

const knowledgeOptions = computed(() => flattenKnowledge(tree.value))
const finished = computed(() => ['PARSED', 'CONFIRMED', 'FAILED'].includes(task.value?.status || ''))
const securityChecks = computed(() => task.value?.securityChecks || [])

// 异步轮询/预览刷新后，按事件编号去重提示（同一拦截只弹一次）
watch(
  () => task.value?.securityChecks,
  (checks) => {
    if (checks?.length) {
      notifySecurityChecks(checks)
    }
  }
)

const editVisible = ref(false)
const editingItem = ref<ImportItem | null>(null)
const editForm = reactive<ImportItemForm>({
  stem: '',
  options: [],
  answer: '',
  questionType: 'SINGLE_CHOICE',
  difficulty: 3,
  knowledgeIds: []
})

function stopPolling() {
  if (timer) {
    window.clearInterval(timer)
    timer = undefined
  }
}

function startPolling() {
  stopPolling()
  timer = window.setInterval(async () => {
    if (!task.value) return
    try {
      task.value = await importTask(task.value.id)
      if (['PARSED', 'CONFIRMED', 'FAILED'].includes(task.value.status)) {
        stopPolling()
        if (task.value.status !== 'FAILED') {
          await loadPreview()
        }
      }
    } catch {
      stopPolling()
    }
  }, 1500)
}

async function doUpload(options: UploadRequestOptions) {
  uploading.value = true
  try {
    const uploaded = await uploadImport(options.file as File)
    task.value = uploaded
    preview.value = []
    total.value = 0
    if (uploaded.status === 'FAILED') {
      ElMessage.error(uploaded.errorMsg || '文档解析失败')
    } else {
      ElMessage.success('文件已上传并通过安全检查，解析完成')
      await loadPreview()
    }
  } catch (err) {
    // 安全类错误（DOCX_REJECTED 等）由专用弹窗提示，request.ts 已跳过全局消息
    if (err instanceof ApiError) {
      showSecurityErrorDialog(err, {
        onReselectFile: () => uploadRef.value?.clearFiles()
      })
    }
    uploadRef.value?.clearFiles()
  } finally {
    uploading.value = false
  }
}

async function loadPreview() {
  if (!task.value) return
  const data = await importPreview(task.value.id, { page: page.value, size: size.value })
  preview.value = data.list
  total.value = data.total
}

async function openEdit(item: ImportItem) {
  editingItem.value = item
  Object.assign(editForm, {
    stem: item.stem,
    options: item.options?.length ? item.options.map((option) => ({ ...option })) : [],
    answer: item.answer,
    questionType: item.questionType,
    difficulty: item.difficulty,
    knowledgeIds: item.knowledgeIds || []
  })
  editVisible.value = true
}

async function saveItem() {
  if (!task.value || !editingItem.value) return
  await updateImportItem(task.value.id, editingItem.value.itemNo, editForm)
  ElMessage.success('已保存修正')
  editVisible.value = false
  await loadPreview()
}

function handleSelection(rows: ImportItem[]) {
  selectedRows.value = rows
}

async function confirmAll() {
  if (!task.value) return
  const rows = selectedRows.value
  if (!rows.length) {
    ElMessage.warning('请先勾选需要入库的题目')
    return
  }
  if (rows.some((row) => row.blocked)) {
    ElMessage.error('包含被安全策略拦截的题目，请先排除')
    return
  }
  const result = await confirmImport(task.value.id, rows.map((row) => row.itemNo))
  ElMessage.success(`已入库 ${result.createdQuestionIds.length} 道试题`)
  selectedRows.value = []
  await loadPreview()
  // 刷新检查记录，展示「确认入库」结果
  task.value = await importTask(task.value.id)
}

onMounted(async () => {
  tree.value = await knowledgeTree()
})
onBeforeUnmount(stopPolling)
</script>

<template>
  <div class="page">
    <h2 class="page-title">docx 试卷导入</h2>

    <div class="panel">
      <el-upload
        ref="uploadRef"
        drag
        :auto-upload="true"
        :show-file-list="false"
        :http-request="doUpload"
        accept=".docx"
        :disabled="uploading"
      >
        <div class="upload-text">
          <div>将 .docx 试卷文件拖到此处，或<em>点击上传</em></div>
          <div class="muted">仅支持 docx；解析完成后可在预览中修正并确认入库</div>
        </div>
      </el-upload>

      <div v-if="task" class="task-info">
        <el-descriptions :column="4" border size="small">
          <el-descriptions-item label="任务 ID">{{ task.id }}</el-descriptions-item>
          <el-descriptions-item label="文件名">{{ task.fileName }}</el-descriptions-item>
          <el-descriptions-item label="状态">
            <el-tag :type="task.status === 'PARSED' || task.status === 'CONFIRMED' ? 'success' : task.status === 'FAILED' ? 'danger' : 'warning'" size="small">
              {{ task.status === 'PARSED' ? '解析完成' : task.status === 'CONFIRMED' ? '已确认入库' : task.status === 'FAILED' ? '解析失败' : '解析中' }}
            </el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="识别题目数">{{ task.questionCount ?? '-' }}</el-descriptions-item>
          <el-descriptions-item label="创建时间">{{ formatDateTime(task.createdAt) }}</el-descriptions-item>
          <el-descriptions-item label="完成时间">{{ formatDateTime(task.finishedAt) }}</el-descriptions-item>
          <el-descriptions-item label="错误信息" :span="2">{{ task.errorMsg || '-' }}</el-descriptions-item>
        </el-descriptions>
        <AiSecurityPanel :checks="securityChecks" item-unit="项" title="导入安全检查" />
      </div>
    </div>

    <div class="panel" v-if="finished">
      <div class="panel-head">
        <span>解析预览</span>
        <el-button type="primary" :disabled="!selectedRows.length" @click="confirmAll">
          确认入库（已选 {{ selectedRows.length }} 题）
        </el-button>
      </div>

      <el-table :data="preview" @selection-change="handleSelection">
        <el-table-column type="selection" width="48" :selectable="(row: ImportItem) => !row.blocked" />
        <el-table-column prop="itemNo" label="题号" width="70" />
        <el-table-column label="题型" width="110">
          <template #default="{ row }">{{ questionTypeLabel(row.questionType) }}</template>
        </el-table-column>
        <el-table-column prop="stem" label="题干" min-width="280" show-overflow-tooltip />
        <el-table-column label="难度" width="90">
          <template #default="{ row }">{{ difficultyLabel(row.difficulty) }}</template>
        </el-table-column>
        <el-table-column prop="answer" label="参考答案" width="140" show-overflow-tooltip />
        <el-table-column label="安全标记" width="120">
          <template #default="{ row }">
            <el-tag v-if="row.blocked" type="danger" size="small">已拦截</el-tag>
            <el-tag v-else type="success" size="small">正常</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="100">
          <template #default="{ row }">
            <el-button link type="primary" @click="openEdit(row)">修正</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="table-footer">
        <el-pagination
          v-model:current-page="page"
          v-model:page-size="size"
          :total="total"
          layout="total, prev, pager, next"
          @current-change="loadPreview"
        />
      </div>
    </div>

    <el-dialog v-model="editVisible" title="修正解析结果" width="720px" destroy-on-close>
      <el-form :model="editForm" label-width="90px">
        <el-form-item label="题型">
          <el-select v-model="editForm.questionType" style="width: 100%">
            <el-option v-for="item in questionTypeOptions" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="题干">
          <el-input v-model="editForm.stem" type="textarea" :rows="4" />
        </el-form-item>
        <el-form-item label="选项">
          <div style="width: 100%">
            <div v-for="(option, index) in editForm.options" :key="index" class="option-row">
              <el-input v-model="option.key" style="width: 70px" />
              <el-input v-model="option.content" />
              <el-button link type="danger" @click="editForm.options.splice(index, 1)">删除</el-button>
            </div>
            <el-button link type="primary" @click="editForm.options.push({ key: String.fromCharCode(65 + editForm.options.length), content: '' })">
              添加选项
            </el-button>
          </div>
        </el-form-item>
        <el-form-item label="参考答案">
          <el-input v-model="editForm.answer" />
        </el-form-item>
        <el-form-item label="难度">
          <el-select v-model="editForm.difficulty" style="width: 160px">
            <el-option v-for="item in difficultyOptions" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
        </el-form-item>
        <el-form-item label="知识点">
          <el-select v-model="editForm.knowledgeIds" multiple filterable placeholder="可多选" style="width: 100%">
            <el-option v-for="item in knowledgeOptions" :key="item.id" :label="item.label" :value="item.id" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="editVisible = false">取消</el-button>
        <el-button type="primary" @click="saveItem">保存修正</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.upload-text {
  padding: 24px 0;
  line-height: 2;
}

.upload-text em {
  color: #409eff;
  font-style: normal;
}

.task-info {
  margin-top: 16px;
}

.panel-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 12px;
  font-weight: 600;
}

.option-row {
  display: flex;
  gap: 8px;
  align-items: center;
  margin-bottom: 8px;
}
</style>
