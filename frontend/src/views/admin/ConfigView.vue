<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  createLlmModel,
  deleteLlmModel,
  listLlmModels,
  setLlmModelDefault,
  setLlmModelEnabled,
  testLlmModel,
  updateLlmModel
} from '@/api/llmModels'
import type { LlmModelForm, LlmModelItem, LlmModelTestResult } from '@/types/api'

// ====== 场景字典（与后端 AiScene 对齐） ======
const sceneOptions: { value: string; label: string }[] = [
  { value: 'CHAT', label: '智能答疑' },
  { value: 'GRADE', label: '作业批改' },
  { value: 'VARIANT', label: '题目变式' },
  { value: 'IMAGE', label: '图像生成' },
  { value: 'GENERAL', label: '通用' }
]

const sceneTagType: Record<string, string> = {
  CHAT: 'primary',
  GRADE: 'success',
  VARIANT: 'warning',
  GENERAL: ''
}

function sceneLabel(scene: string): string {
  return sceneOptions.find((s) => s.value === scene)?.label ?? scene
}

// ====== 列表加载 ======
const loading = ref(false)
const list = ref<LlmModelItem[]>([])

async function load() {
  loading.value = true
  try {
    list.value = await listLlmModels()
  } finally {
    loading.value = false
  }
}

// ====== 新增 / 编辑弹窗 ======
const formVisible = ref(false)
const editingId = ref<number | null>(null)
const saving = ref(false)
const form = reactive<LlmModelForm>({
  name: '',
  provider: 'openai-compatible',
  baseUrl: '',
  apiKey: '',
  modelId: '',
  scene: 'CHAT',
  remark: ''
})

function openCreate() {
  editingId.value = null
  Object.assign(form, {
    name: '',
    provider: 'openai-compatible',
    baseUrl: '',
    apiKey: '',
    modelId: '',
    scene: 'CHAT',
    remark: ''
  })
  formVisible.value = true
}

function openEdit(row: LlmModelItem) {
  editingId.value = row.id
  Object.assign(form, {
    name: row.name,
    provider: row.provider,
    baseUrl: row.baseUrl,
    apiKey: '',
    modelId: row.modelId,
    scene: row.scene,
    remark: row.remark || ''
  })
  formVisible.value = true
}

async function save() {
  if (!form.name.trim()) {
    ElMessage.warning('请填写模型名称')
    return
  }
  if (!form.baseUrl.trim()) {
    ElMessage.warning('请填写接口地址')
    return
  }
  if (!editingId.value && !form.apiKey?.trim()) {
    ElMessage.warning('新增模型时必须填写 API Key')
    return
  }
  if (!form.modelId.trim()) {
    ElMessage.warning('请填写模型标识')
    return
  }
  saving.value = true
  try {
    const payload: LlmModelForm = {
      name: form.name.trim(),
      provider: form.provider,
      baseUrl: form.baseUrl.trim(),
      apiKey: form.apiKey?.trim() || undefined,
      modelId: form.modelId.trim(),
      scene: form.scene,
      remark: form.remark?.trim() || undefined
    }
    if (editingId.value) {
      await updateLlmModel(editingId.value, payload)
      ElMessage.success('已更新')
    } else {
      await createLlmModel(payload)
      ElMessage.success('已新增')
    }
    formVisible.value = false
    await load()
  } catch {
    // 错误提示已由 request.ts 拦截器统一弹出
  } finally {
    saving.value = false
  }
}

// ====== 删除 / 启停 / 设默认 ======
async function doDelete(row: LlmModelItem) {
  await ElMessageBox.confirm(
    `确认删除模型「${row.name}」？删除后该场景将回退到其他可用模型或演示模式。`,
    '删除确认',
    { type: 'warning' }
  )
  try {
    await deleteLlmModel(row.id)
    ElMessage.success('已删除')
    await load()
  } catch {
    // 拦截器已提示
  }
}

const togglingIds = ref<Set<number>>(new Set())

async function onToggleEnabled(row: LlmModelItem, enabled: boolean) {
  togglingIds.value.add(row.id)
  try {
    await setLlmModelEnabled(row.id, enabled)
    row.enabled = enabled ? 1 : 0
    ElMessage.success(enabled ? '已启用' : '已停用')
    await load()
  } catch {
    // 失败时恢复开关状态（load 也会重新拉取）
    row.enabled = enabled ? 0 : 1
  } finally {
    togglingIds.value.delete(row.id)
  }
}

async function doSetDefault(row: LlmModelItem) {
  await ElMessageBox.confirm(
    `确认将「${row.name}」设为场景「${sceneLabel(row.scene)}」的默认模型？`,
    '设为默认',
    { type: 'info' }
  )
  try {
    await setLlmModelDefault(row.id)
    ElMessage.success('已设为默认')
    await load()
  } catch {
    // 拦截器已提示
  }
}

// ====== 连接测试 ======
const testingIds = ref<Set<number>>(new Set())
const testResultMap = ref<Map<number, LlmModelTestResult>>(new Map())
const testingRow = ref<LlmModelItem | null>(null)

async function doTest(row: LlmModelItem) {
  testingIds.value.add(row.id)
  testingRow.value = row
  try {
    const result = await testLlmModel(row.id)
    testResultMap.value.set(row.id, result)
    if (result.success) {
      ElMessage.success(`连接成功（${result.latencyMs}ms）`)
    } else {
      ElMessage.error(`连接失败：${result.message}`)
    }
  } catch {
    // HTTP 层错误已由拦截器提示；业务失败（success=false）已在上面处理
  } finally {
    testingIds.value.delete(row.id)
    testingRow.value = null
  }
}

onMounted(load)
</script>

<template>
  <div class="page">
    <h2 class="page-title">大模型配置</h2>

    <div class="panel">
      <div class="filters">
        <el-button type="primary" @click="openCreate">新增模型</el-button>
        <span class="muted small">
          统一管理各场景使用的 OpenAI 兼容大模型；未配置或全部停用时系统回退演示模式
        </span>
      </div>

      <el-table v-loading="loading" :data="list" empty-text="暂无模型配置，请先新增">
        <el-table-column prop="name" label="模型名称" min-width="140">
          <template #default="{ row }">
            <span>{{ row.name }}</span>
            <el-tag v-if="row.isDefault === 1" type="success" size="small" effect="light" style="margin-left: 6px">
              默认
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="适用场景" width="110">
          <template #default="{ row }">
            <el-tag :type="(sceneTagType[row.scene] as any) || 'info'" size="small" effect="light">
              {{ sceneLabel(row.scene) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="modelId" label="模型标识" min-width="150" show-overflow-tooltip />
        <el-table-column prop="baseUrl" label="接口地址" min-width="200" show-overflow-tooltip />
        <el-table-column label="API Key" width="130">
          <template #default="{ row }">
            <span class="muted">{{ row.apiKeyMasked || '-' }}</span>
          </template>
        </el-table-column>
        <el-table-column label="启用" width="80">
          <template #default="{ row }">
            <el-switch
              :model-value="row.enabled === 1"
              :loading="togglingIds.has(row.id)"
              @change="(val: any) => onToggleEnabled(row, !!val)"
            />
          </template>
        </el-table-column>
        <el-table-column prop="remark" label="备注" min-width="120" show-overflow-tooltip>
          <template #default="{ row }">{{ row.remark || '-' }}</template>
        </el-table-column>
        <el-table-column label="操作" width="250" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
            <el-button
              link
              type="primary"
              :loading="testingIds.has(row.id)"
              @click="doTest(row)"
            >
              连接测试
            </el-button>
            <el-button
              link
              type="primary"
              :disabled="row.isDefault === 1"
              @click="doSetDefault(row)"
            >
              设为默认
            </el-button>
            <el-button link type="danger" @click="doDelete(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <!-- 测试结果面板 -->
    <div v-for="[id, result] in testResultMap" :key="id" class="panel test-panel">
      <div class="test-title">
        「{{ list.find((m) => m.id === id)?.name || id }}」连接测试结果
        <el-tag :type="result.success ? 'success' : 'danger'" size="small" style="margin-left: 8px">
          {{ result.success ? '连接成功' : '连接失败' }}
        </el-tag>
      </div>
      <div class="test-body">
        <span>耗时：{{ result.latencyMs }}ms</span>
        <span v-if="result.modelName">模型：{{ result.modelName }}</span>
      </div>
      <div class="test-message" :class="{ 'test-fail': !result.success }">{{ result.message }}</div>
    </div>

    <!-- 新增 / 编辑弹窗 -->
    <el-dialog
      v-model="formVisible"
      :title="editingId ? '编辑模型' : '新增模型'"
      width="580px"
      destroy-on-close
    >
      <el-form :model="form" label-width="100px" label-position="right">
        <el-form-item label="模型名称" required>
          <el-input v-model="form.name" placeholder="如：智谱 GLM-4.6" maxlength="64" />
        </el-form-item>
        <el-form-item label="供应商标识">
          <el-input v-model="form.provider" disabled />
          <div class="form-tip">当前版本固定使用 OpenAI 兼容协议</div>
        </el-form-item>
        <el-form-item label="接口地址" required>
          <el-input v-model="form.baseUrl" placeholder="如：https://open.bigmodel.cn/api/paas/v4" maxlength="255" />
        </el-form-item>
        <el-form-item :label="editingId ? 'API Key' : 'API Key'" :required="!editingId">
          <el-input
            v-model="form.apiKey"
            type="password"
            show-password
            autocomplete="new-password"
            :placeholder="editingId ? '留空 = 保留原 Key' : '如：sk-xxxxxxxx'"
            maxlength="512"
          />
          <div class="form-tip">
            仅存储于后端数据库，任何情况下不以明文返回前端
          </div>
        </el-form-item>
        <el-form-item label="模型标识" required>
          <el-input v-model="form.modelId" placeholder="如：glm-4.6" maxlength="128" />
        </el-form-item>
        <el-form-item label="适用场景" required>
          <el-select v-model="form.scene" style="width: 100%">
            <el-option v-for="s in sceneOptions" :key="s.value" :label="s.label" :value="s.value" />
          </el-select>
          <div class="form-tip">
            各业务场景按此路由；「通用」可作为未单独配置场景的兜底
          </div>
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="form.remark" type="textarea" :rows="2" placeholder="可选" maxlength="255" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="formVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.muted {
  color: #909399;
}
.small {
  font-size: 12px;
}
.form-tip {
  margin-top: 4px;
  color: #909399;
  font-size: 12px;
  line-height: 1.5;
}
.test-panel {
  margin-top: 12px;
}
.test-title {
  font-weight: 600;
  margin-bottom: 8px;
}
.test-body {
  display: flex;
  gap: 24px;
  color: #606266;
  font-size: 13px;
  margin-bottom: 6px;
}
.test-message {
  color: #67c23a;
  font-size: 13px;
  line-height: 1.6;
  word-break: break-all;
}
.test-fail {
  color: #f56c6c;
}
</style>
