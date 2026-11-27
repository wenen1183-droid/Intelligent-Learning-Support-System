<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { pageAiAudit, pageWebAudit, traceAudit } from '@/api/admin'
import type { AiAuditLog, TraceResult, WebAuditLog } from '@/types/api'
import { formatDateTime } from '@/utils/format'

const tab = ref<'ai' | 'web'>('ai')

const aiQuery = reactive({
  page: 1,
  size: 20,
  userId: null as number | null,
  callType: '',
  status: '',
  range: [] as string[]
})
const aiLoading = ref(false)
const aiList = ref<AiAuditLog[]>([])
const aiTotal = ref(0)

const webQuery = reactive({
  page: 1,
  size: 20,
  userId: null as number | null,
  operationType: '',
  range: [] as string[]
})
const webLoading = ref(false)
const webList = ref<WebAuditLog[]>([])
const webTotal = ref(0)

const callTypeOptions = [
  { label: '对话答疑', value: 'LLM_CHAT' },
  { label: '主观题批改', value: 'LLM_GRADE' },
  { label: '题目变式', value: 'LLM_VARIANT' }
]

const aiStatusOptions = [
  { label: '成功', value: 'SUCCESS' },
  { label: '失败', value: 'FAILED' },
  { label: '超时', value: 'TIMEOUT' },
  { label: '已拦截', value: 'BLOCKED' }
]

const traceVisible = ref(false)
const traceLoading = ref(false)
const traceResult = ref<TraceResult | null>(null)
const traceRequestId = ref('')

function dateParams(range: string[]) {
  return {
    startDate: range?.[0] || undefined,
    endDate: range?.[1] || undefined
  }
}

async function loadAi() {
  aiLoading.value = true
  try {
    const data = await pageAiAudit({
      page: aiQuery.page,
      size: aiQuery.size,
      userId: aiQuery.userId ?? undefined,
      callType: aiQuery.callType || undefined,
      status: aiQuery.status || undefined,
      ...dateParams(aiQuery.range)
    })
    aiList.value = data.list
    aiTotal.value = data.total
  } finally {
    aiLoading.value = false
  }
}

async function loadWeb() {
  webLoading.value = true
  try {
    const data = await pageWebAudit({
      page: webQuery.page,
      size: webQuery.size,
      userId: webQuery.userId ?? undefined,
      operationType: webQuery.operationType || undefined,
      ...dateParams(webQuery.range)
    })
    webList.value = data.list
    webTotal.value = data.total
  } finally {
    webLoading.value = false
  }
}

async function openTrace(requestId: string) {
  traceRequestId.value = requestId
  traceVisible.value = true
  traceLoading.value = true
  traceResult.value = null
  try {
    traceResult.value = await traceAudit(requestId)
  } finally {
    traceLoading.value = false
  }
}

function onTabChange(name: string | number) {
  if (name === 'ai' && !aiList.value.length) loadAi()
  if (name === 'web' && !webList.value.length) loadWeb()
}

onMounted(loadAi)
</script>

<template>
  <div class="page">
    <h2 class="page-title">AI 审计查询</h2>

    <el-tabs :model-value="tab" @tab-change="onTabChange">
      <el-tab-pane label="AI 调用审计" name="ai">
        <div class="panel">
          <div class="filters">
            <el-input v-model.number="aiQuery.userId" placeholder="用户 ID" clearable style="width: 140px" />
            <el-select v-model="aiQuery.callType" placeholder="调用类型" clearable style="width: 160px">
              <el-option v-for="item in callTypeOptions" :key="item.value" :label="item.label" :value="item.value" />
            </el-select>
            <el-select v-model="aiQuery.status" placeholder="状态" clearable style="width: 130px">
              <el-option v-for="item in aiStatusOptions" :key="item.value" :label="item.label" :value="item.value" />
            </el-select>
            <el-date-picker
              v-model="aiQuery.range"
              type="daterange"
              value-format="YYYY-MM-DD"
              start-placeholder="开始日期"
              end-placeholder="结束日期"
              style="width: 260px"
            />
            <el-button type="primary" @click="aiQuery.page = 1; loadAi()">查询</el-button>
          </div>

          <el-table v-loading="aiLoading" :data="aiList" empty-text="暂无 AI 审计记录">
            <el-table-column prop="id" label="ID" width="70" />
            <el-table-column prop="userId" label="用户" width="80">
              <template #default="{ row }">{{ row.userId ?? '-' }}</template>
            </el-table-column>
            <el-table-column label="调用类型" width="120">
              <template #default="{ row }">
                {{ callTypeOptions.find((i) => i.value === row.callType)?.label || row.callType }}
              </template>
            </el-table-column>
            <el-table-column prop="provider" label="供应商" width="110" />
            <el-table-column prop="modelName" label="模型" width="130" />
            <el-table-column label="状态" width="90">
              <template #default="{ row }">
                <el-tag :type="row.status === 'SUCCESS' ? 'success' : 'danger'" size="small">
                  {{ row.status }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="耗时(ms)" width="100">
              <template #default="{ row }">{{ row.durationMs ?? '-' }}</template>
            </el-table-column>
            <el-table-column label="requestId" min-width="200">
              <template #default="{ row }">
                <el-button link type="primary" @click="openTrace(row.requestId)">{{ row.requestId }}</el-button>
              </template>
            </el-table-column>
            <el-table-column label="时间" width="170">
              <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
            </el-table-column>
          </el-table>

          <div class="table-footer">
            <el-pagination
              v-model:current-page="aiQuery.page"
              v-model:page-size="aiQuery.size"
              :total="aiTotal"
              layout="total, prev, pager, next"
              @current-change="loadAi"
            />
          </div>
        </div>
      </el-tab-pane>

      <el-tab-pane label="操作审计" name="web">
        <div class="panel">
          <div class="filters">
            <el-input v-model.number="webQuery.userId" placeholder="用户 ID" clearable style="width: 140px" />
            <el-input v-model="webQuery.operationType" placeholder="操作类型，如 LOGIN" clearable style="width: 200px" />
            <el-date-picker
              v-model="webQuery.range"
              type="daterange"
              value-format="YYYY-MM-DD"
              start-placeholder="开始日期"
              end-placeholder="结束日期"
              style="width: 260px"
            />
            <el-button type="primary" @click="webQuery.page = 1; loadWeb()">查询</el-button>
          </div>

          <el-table v-loading="webLoading" :data="webList" empty-text="暂无操作审计记录">
            <el-table-column prop="id" label="ID" width="70" />
            <el-table-column prop="userId" label="用户" width="80">
              <template #default="{ row }">{{ row.userId ?? '-' }}</template>
            </el-table-column>
            <el-table-column prop="operationType" label="操作类型" width="190" />
            <el-table-column prop="module" label="模块" width="130" />
            <el-table-column label="方法" width="80">
              <template #default="{ row }">{{ row.method }}</template>
            </el-table-column>
            <el-table-column prop="path" label="路径" min-width="200" show-overflow-tooltip />
            <el-table-column label="状态码" width="90">
              <template #default="{ row }">
                <el-tag :type="row.statusCode === 200 ? 'success' : 'warning'" size="small">
                  {{ row.statusCode ?? '-' }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="requestId" min-width="200">
              <template #default="{ row }">
                <el-button link type="primary" @click="openTrace(row.requestId)">{{ row.requestId }}</el-button>
              </template>
            </el-table-column>
            <el-table-column label="时间" width="170">
              <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
            </el-table-column>
          </el-table>

          <div class="table-footer">
            <el-pagination
              v-model:current-page="webQuery.page"
              v-model:page-size="webQuery.size"
              :total="webTotal"
              layout="total, prev, pager, next"
              @current-change="loadWeb"
            />
          </div>
        </div>
      </el-tab-pane>
    </el-tabs>

    <el-dialog v-model="traceVisible" title="requestId 双向溯源" width="900px" destroy-on-close>
      <div v-loading="traceLoading">
        <h4>requestId：{{ traceRequestId }}</h4>
        <el-descriptions v-if="traceResult?.webLog" title="操作日志" :column="2" border size="small">
          <el-descriptions-item label="用户">{{ traceResult.webLog.userId ?? '-' }}</el-descriptions-item>
          <el-descriptions-item label="操作类型">{{ traceResult.webLog.operationType }}</el-descriptions-item>
          <el-descriptions-item label="模块">{{ traceResult.webLog.module }}</el-descriptions-item>
          <el-descriptions-item label="请求">{{ traceResult.webLog.method }} {{ traceResult.webLog.path }}</el-descriptions-item>
          <el-descriptions-item label="状态码">{{ traceResult.webLog.statusCode ?? '-' }}</el-descriptions-item>
          <el-descriptions-item label="耗时(ms)">{{ traceResult.webLog.durationMs ?? '-' }}</el-descriptions-item>
          <el-descriptions-item label="IP">{{ traceResult.webLog.ip || '-' }}</el-descriptions-item>
          <el-descriptions-item label="时间">{{ formatDateTime(traceResult.webLog.createdAt) }}</el-descriptions-item>
        </el-descriptions>
        <el-empty v-else description="未找到对应的操作日志" :image-size="60" />

        <h4 style="margin-top: 16px">AI 调用日志</h4>
        <el-table v-if="traceResult?.aiLogs?.length" :data="traceResult.aiLogs" size="small">
          <el-table-column prop="callType" label="调用类型" width="130" />
          <el-table-column prop="provider" label="供应商" width="110" />
          <el-table-column prop="modelName" label="模型" width="130" />
          <el-table-column prop="status" label="状态" width="90" />
          <el-table-column prop="errorCode" label="错误码" width="100">
            <template #default="{ row }">{{ row.errorCode || '-' }}</template>
          </el-table-column>
          <el-table-column label="时间" width="170">
            <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
          </el-table-column>
        </el-table>
        <el-empty v-else description="该请求没有关联的 AI 调用日志" :image-size="60" />
      </div>
    </el-dialog>
  </div>
</template>
