<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Cpu, Loading, Picture, PictureFilled } from '@element-plus/icons-vue'
import { knowledgeTree } from '@/api/knowledge'
import {
  confirmKgPlan,
  createKnowledgeGraphTask,
  deleteKgTask,
  downloadKgImage,
  downloadKgPdf,
  generateKgPlan,
  getKnowledgeGraphTask,
  hotKnowledge,
  knowledgeGraphStatus,
  pageKnowledgeGraphTasks,
  publishKgTask,
  retryKgImage,
  retryKgPdf,
  startKgGeneration
} from '@/api/knowledgeGraph'
import { myClasses } from '@/api/admin'
import type {
  AiSecurityCheckItem,
  HotKnowledgeItem,
  KnowledgeGraphPlanView,
  KnowledgeGraphStatus,
  KnowledgeGraphTaskView,
  KnowledgeNode,
  MyClass
} from '@/types/api'
import { flattenKnowledge } from '@/utils/knowledge'
import AiSecurityPanel from '@/components/ai/AiSecurityPanel.vue'
import { notifySecurityChecks, showSecurityErrorDialog } from '@/composables/useSecurityNotice'
import { ApiError } from '@/api/request'
import {
  formatDateTime,
  kgImageStatusLabels,
  kgPublishStatusLabels,
  kgTaskStatusLabels,
  labelOf
} from '@/utils/format'

// ====== V2.11 M5：AI 知识图解（第二步全流程） ======
// 新流程：班级高频错题 → 教师选择知识点 → 生成图解内容方案（DeepSeek）→ 教师确认
//        → 逐张生成图片（豆包）→ 自动合成 PDF → 教师预览并下发 → 学生查看。
// 所有生成结果均来自后端真实模型调用，失败时如实展示原因，不伪造任何结果。
const kgStatus = ref<KnowledgeGraphStatus | null>(null)
const kgTasks = ref<KnowledgeGraphTaskView[]>([])
const kgTotal = ref(0)
const kgQuery = reactive({ page: 1, size: 5 })
const myClassList = ref<MyClass[]>([])
const kgCreateVisible = ref(false)
const kgCreating = ref(false)
const kgForm = reactive({
  classId: null as number | null,
  title: '',
  knowledgeIds: [] as number[],
  contentModelId: null as number | null,
  imageModelId: null as number | null
})
// 创建对话框：班级高频错题（选择知识点的数据来源，真实统计，不伪造）
const kgHotItems = ref<HotKnowledgeItem[]>([])
const kgHotLoading = ref(false)

async function loadKgStatus() {
  kgStatus.value = await knowledgeGraphStatus()
}

async function loadKgTasks() {
  const data = await pageKnowledgeGraphTasks(kgQuery.page, kgQuery.size)
  kgTasks.value = data.list
  kgTotal.value = data.total
}

async function loadKgHot() {
  if (!kgForm.classId) {
    kgHotItems.value = []
    return
  }
  kgHotLoading.value = true
  try {
    kgHotItems.value = await hotKnowledge(kgForm.classId, 5)
  } catch {
    kgHotItems.value = []
  } finally {
    kgHotLoading.value = false
  }
}

/** 高频错题知识点点击：选中/取消选中（与知识点树选择保持同一数据源） */
function toggleHotKnowledge(item: HotKnowledgeItem) {
  const index = kgForm.knowledgeIds.indexOf(item.knowledgeId)
  if (index >= 0) {
    kgForm.knowledgeIds.splice(index, 1)
  } else {
    kgForm.knowledgeIds.push(item.knowledgeId)
  }
}

function openKgCreate() {
  kgForm.classId = myClassList.value[0]?.id || null
  kgForm.title = ''
  kgForm.knowledgeIds = []
  kgForm.contentModelId = kgStatus.value?.contentPlannerOptions[0]?.id ?? null
  kgForm.imageModelId = kgStatus.value?.imageModelOptions[0]?.id ?? null
  kgCreateVisible.value = true
  void loadKgHot()
}

async function saveKgCreate() {
  if (!kgForm.classId) {
    ElMessage.warning('请选择来源班级')
    return
  }
  if (!kgForm.title.trim()) {
    ElMessage.warning('请填写图解标题')
    return
  }
  if (!kgForm.knowledgeIds.length) {
    ElMessage.warning('请至少选择一个知识点')
    return
  }
  kgCreating.value = true
  try {
    const taskId = await createKnowledgeGraphTask({
      classId: kgForm.classId,
      title: kgForm.title.trim(),
      knowledgeIds: kgForm.knowledgeIds,
      contentModelId: kgForm.contentModelId || undefined,
      imageModelId: kgForm.imageModelId || undefined
    })
    ElMessage.success(`图解任务已创建（ID ${taskId}），下一步生成内容方案`)
    kgCreateVisible.value = false
    await loadKgTasks()
  } finally {
    kgCreating.value = false
  }
}

// ====== 图解任务流程管理（方案 → 图片 → PDF → 下发） ======
const kgDetailVisible = ref(false)
const kgDetailLoading = ref(false)
const kgDetail = ref<KnowledgeGraphTaskView | null>(null)

/** 当前图解任务的后端真实安全检查记录（任务级 + 逐张图片） */
const kgSecurityChecks = computed<AiSecurityCheckItem[]>(() => kgDetail.value?.securityChecks || [])

// 任务详情每次刷新后按事件编号去重提示（同一拦截/复核只弹一次）
watch(kgDetail, (value) => {
  if (value?.securityChecks?.length) {
    notifySecurityChecks(value.securityChecks)
  }
})
const kgPlanLoading = ref(false)
const kgPlanForm = reactive({ modelId: null as number | null, imageCount: 6 })
// 已完成图片的本地预览（blob URL，代理下载，不暴露供应商临时链接）
const kgImageUrls = ref<Record<number, string>>({})
let kgTimer: number | undefined

/** 解析任务已落库的内容方案（contentPlan 为 JSON 字符串） */
const kgPlanStored = computed<{ title: string; overview: string; pages: { seq: number; title: string; explain: string; imagePrompt: string }[] } | null>(() => {
  const raw = kgDetail.value?.contentPlan
  if (!raw) return null
  try {
    const parsed = JSON.parse(raw) as KnowledgeGraphPlanView
    if (!parsed || !Array.isArray(parsed.pages)) return null
    return parsed
  } catch {
    return null
  }
})

const kgPlanConfirmed = computed(() => kgDetail.value?.planConfirmedAt != null)
/** 是否允许启动图片生成：方案已确认、非生成中、未下发 */
const kgCanGenerate = computed(() => {
  const status = kgDetail.value?.status
  return !!kgPlanConfirmed.value && status !== 'GENERATING' && kgDetail.value?.publishStatus !== 'PUBLISHED'
})
/** 是否允许重试合成 PDF：全部图片完成但 PDF 未生成 */
const kgCanRetryPdf = computed(() => {
  const detail = kgDetail.value
  if (!detail) return false
  const allDone = detail.images.length > 0 && detail.images.every((img) => img.status === 'DONE')
  return allDone && !detail.pdfUrl && detail.publishStatus !== 'PUBLISHED'
})

function stopKgPolling() {
  if (kgTimer) {
    window.clearInterval(kgTimer)
    kgTimer = undefined
  }
}

function releaseKgImages() {
  Object.values(kgImageUrls.value).forEach((url) => URL.revokeObjectURL(url))
  kgImageUrls.value = {}
}

async function loadKgImagePreview(imageId: number) {
  if (kgImageUrls.value[imageId]) return
  try {
    const resp = await downloadKgImage(imageId)
    kgImageUrls.value[imageId] = URL.createObjectURL(resp.data)
  } catch {
    // 图片加载失败不中断流程管理，缩略图位置保持占位
  }
}

/** 轮询任务详情：图片生成中每 3 秒刷新一次（进度来自逐张状态落库，刷新即可恢复） */
function startKgPolling() {
  stopKgPolling()
  kgTimer = window.setInterval(async () => {
    if (!kgDetail.value) return
    try {
      const fresh = await getKnowledgeGraphTask(kgDetail.value.id)
      const wasGenerating = kgDetail.value.status === 'GENERATING'
      kgDetail.value = fresh
      fresh.images.filter((img) => img.status === 'DONE' && !kgImageUrls.value[img.id]).forEach((img) => void loadKgImagePreview(img.id))
      if (wasGenerating && fresh.status !== 'GENERATING') {
        await loadKgTasks()
        if (fresh.status === 'COMPLETED') {
          ElMessage.success('图片全部生成完成，PDF 已自动合成')
        }
      }
      if (fresh.status !== 'GENERATING') {
        stopKgPolling()
      }
    } catch {
      stopKgPolling()
    }
  }, 3000)
}

async function openKgDetail(row: KnowledgeGraphTaskView) {
  kgDetailVisible.value = true
  kgDetailLoading.value = true
  releaseKgImages()
  stopKgPolling()
  try {
    kgDetail.value = await getKnowledgeGraphTask(row.id)
    kgPlanForm.modelId = kgDetail.value.contentModelId ?? kgStatus.value?.contentPlannerOptions[0]?.id ?? null
    kgPlanForm.imageCount = kgDetail.value.plannedImageCount || 6
    // 打开时若正在生成则自动恢复轮询（刷新恢复进度展示）
    if (kgDetail.value.status === 'GENERATING') {
      startKgPolling()
    }
    kgDetail.value.images.filter((img) => img.status === 'DONE').forEach((img) => void loadKgImagePreview(img.id))
  } finally {
    kgDetailLoading.value = false
  }
}

function closeKgDetail() {
  stopKgPolling()
  releaseKgImages()
  kgDetailVisible.value = false
}

async function doKgGeneratePlan() {
  if (!kgDetail.value) return
  kgPlanLoading.value = true
  try {
    await generateKgPlan(kgDetail.value.id, {
      modelId: kgPlanForm.modelId || undefined,
      imageCount: kgPlanForm.imageCount
    })
    kgDetail.value = await getKnowledgeGraphTask(kgDetail.value.id)
    ElMessage.success('内容方案已生成，请预览后确认')
  } catch (err) {
    handleKgSecurityError(err)
  } finally {
    kgPlanLoading.value = false
  }
}

async function doKgConfirmPlan() {
  if (!kgDetail.value) return
  try {
    await ElMessageBox.confirm('确认后图片数量将锁定为方案页数，可随时启动图片生成。是否确认该内容方案？', '确认方案', { type: 'info' })
    await confirmKgPlan(kgDetail.value.id)
    kgDetail.value = await getKnowledgeGraphTask(kgDetail.value.id)
    ElMessage.success('方案已确认，可启动图片生成')
  } catch (err) {
    handleKgSecurityError(err)
  }
}

async function doKgStartGeneration() {
  if (!kgDetail.value) return
  if (!kgStatus.value?.imageGenerationReady) {
    ElMessage.warning(kgStatus.value?.blockedReason || '图像生成模型未配置，请联系管理员')
    return
  }
  try {
    await startKgGeneration(kgDetail.value.id)
    kgDetail.value = await getKnowledgeGraphTask(kgDetail.value.id)
    ElMessage.success('图片生成已启动（真实调用图像生成模型，逐张生成需要一些时间）')
    startKgPolling()
  } catch (err) {
    // 提示词被拦截时后端在清理旧图片前终止，已有图片与 PDF 仍可访问
    handleKgSecurityError(err)
  }
}

async function doKgRetryImage(imageId: number) {
  if (!kgDetail.value) return
  try {
    await retryKgImage(kgDetail.value.id, imageId)
    kgDetail.value = await getKnowledgeGraphTask(kgDetail.value.id)
    ElMessage.success('已重新排队生成该图片')
    startKgPolling()
  } catch (err) {
    handleKgSecurityError(err)
  }
}

async function doKgRetryPdf() {
  if (!kgDetail.value) return
  try {
    await retryKgPdf(kgDetail.value.id)
    kgDetail.value = await getKnowledgeGraphTask(kgDetail.value.id)
    ElMessage.success('已重试合成 PDF')
  } catch (err) {
    handleKgSecurityError(err)
  }
}

async function doKgDownloadPdf() {
  if (!kgDetail.value) return
  try {
    const resp = await downloadKgPdf(kgDetail.value.id)
    triggerBlobDownload(resp.data, `知识图解-${kgDetail.value.title}.pdf`)
  } catch (err) {
    // 资源归属/权限校验失败时给出「返回图解列表」
    handleKgSecurityError(err, true)
  }
}

/** 安全错误弹窗（request.ts 已跳过全局消息，保证只弹一次） */
function handleKgSecurityError(err: unknown, backToList = false) {
  if (err instanceof ApiError) {
    showSecurityErrorDialog(
      err,
      backToList
        ? { onBackToList: () => { closeKgDetail(); void loadKgTasks() } }
        : {}
    )
  }
}

async function doKgPublish() {
  if (!kgDetail.value) return
  try {
    await ElMessageBox.confirm('下发后本班学生即可查看该知识图解。是否确认下发？', '下发确认', { type: 'info' })
    await publishKgTask(kgDetail.value.id)
    kgDetail.value = await getKnowledgeGraphTask(kgDetail.value.id)
    ElMessage.success('已下发，学生端可见')
    await loadKgTasks()
  } catch (err) {
    handleKgSecurityError(err, true)
  }
}

/** 删除任务：二次确认，生成中不可删；已下发任务删除后学生端同步不可见 */
async function doKgDelete(row: KnowledgeGraphTaskView) {
  if (row.status === 'GENERATING') {
    ElMessage.warning('图片正在生成中，无法删除，请稍后再试')
    return
  }
  const hint = row.publishStatus === 'PUBLISHED'
    ? '该图解已下发，删除后本班学生将无法再查看，且图片与 PDF 一并清除。是否确认删除？'
    : '删除后该图解的图片与 PDF 将一并清除，不可恢复。是否确认删除？'
  await ElMessageBox.confirm(hint, '删除图解', { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' })
  await deleteKgTask(row.id)
  ElMessage.success('图解任务已删除')
  await loadKgTasks()
}

/** 触发浏览器保存 blob 文件 */
function triggerBlobDownload(blob: Blob, fileName: string) {
  const url = URL.createObjectURL(blob)
  const anchor = document.createElement('a')
  anchor.href = url
  anchor.download = fileName
  document.body.appendChild(anchor)
  anchor.click()
  document.body.removeChild(anchor)
  URL.revokeObjectURL(url)
}

// ====== 布局优化（2026-11-05 用户三轮要求）：纯展示层状态，不影响任务流程与接口 ======
const kgIntroOpen = ref(false) // 页面顶部流程说明默认折叠，节省首屏空间（点击展开）
const kgSplitPercent = ref(45) // 左右两栏宽度百分比（默认左方案 45% : 右图片 55%，可拖动分隔线调整）
const kgMidRef = ref<HTMLElement | null>(null)
const kgWorkspaceMode = ref(false) // 展开工作区：临时收起顶部任务信息与底部操作区，集中查看中间两栏
const KG_LEFT_MIN_PX = 480 // 左栏（文字方案）最小宽度：保证标题、模型名称、表格可读，禁止压成窄条
const KG_RIGHT_MIN_PX = 320 // 右栏（图片预览）最小宽度

/** 拖动分隔线调整两栏宽度：以像素下限钳制（左栏≥480px、右栏≥320px），两栏始终保持可用宽度 */
function onKgSplitterDown(event: MouseEvent) {
  event.preventDefault()
  const box = kgMidRef.value?.getBoundingClientRect()
  if (!box) return
  const move = (ev: MouseEvent) => {
    const minPct = (KG_LEFT_MIN_PX / box.width) * 100
    const maxPct = ((box.width - KG_RIGHT_MIN_PX - 14) / box.width) * 100
    const pct = ((ev.clientX - box.left) / box.width) * 100
    kgSplitPercent.value = Math.round(Math.min(maxPct, Math.max(minPct, pct)) * 10) / 10
  }
  const up = () => {
    document.removeEventListener('mousemove', move)
    document.removeEventListener('mouseup', up)
    document.body.style.cursor = ''
  }
  document.body.style.cursor = 'col-resize'
  document.addEventListener('mousemove', move)
  document.addEventListener('mouseup', up)
}

// ====== 右栏图片（2026-11-06 用户要求：全部原图直接网格排列，取消轮播/缩略图导航/上一张下一张） ======
const kgImgTotal = computed(() => kgDetail.value?.images?.length || 0)
/** 已加载完成的图片地址（点击某张可放大查看，页面仍直接展示全部图片） */
const kgPreviewList = computed(() =>
  (kgDetail.value?.images || []).filter((img) => kgImageUrls.value[img.id]).map((img) => kgImageUrls.value[img.id])
)
const kgPreviewVisible = ref(false)
const kgPreviewIndex = ref(0)

/** 点击某张图片放大查看（从该张开始浏览，不替代页面中的直接展示） */
function openKgPreview(imgId: number) {
  const idx = kgPreviewList.value.indexOf(kgImageUrls.value[imgId])
  if (idx < 0) return
  kgPreviewIndex.value = idx
  kgPreviewVisible.value = true
}

/** 图片标题：优先取方案分页标题（纯展示，无方案数据时退回“第 N 张”） */
function kgImageTitle(img: { id: number; seq: number; status: string; imageUrl: string | null; errorMsg: string | null }): string {
  const page = kgPlanStored.value?.pages?.[img.seq - 1]
  return page?.title || `第 ${img.seq} 张`
}

// ====== 知识点树（新建图解任务对话框选择知识点使用） ======
const tree = ref<KnowledgeNode[]>([])
const knowledgeOptions = computed(() => flattenKnowledge(tree.value))
const knowledgeAvailable = computed(() => knowledgeOptions.value.length > 0)

onMounted(async () => {
  const [treeData, classList] = await Promise.all([knowledgeTree(), myClasses()])
  tree.value = treeData
  myClassList.value = classList
  await Promise.all([loadKgStatus(), loadKgTasks()])
})
onBeforeUnmount(() => {
  stopKgPolling()
  releaseKgImages()
})
</script>

<template>
  <div class="page">
    <h2 class="page-title">AI 知识图解</h2>

    <!-- V2.11 M5：新流程配置状态与任务管理 -->
    <div class="panel" style="margin-bottom: 16px">
      <div class="kg-intro-row">
        <el-button link type="primary" size="small" @click="kgIntroOpen = !kgIntroOpen">
          {{ kgIntroOpen ? '收起流程说明' : '展开流程说明' }}
        </el-button>
        <span v-if="!kgIntroOpen" class="muted kg-intro-hint">
          新流程：班级高频错题 → 选知识点 → 生成内容方案 → 确认 → 生成图片 → 合成 PDF → 下发，全程真实模型调用
        </span>
      </div>
      <el-alert v-if="kgIntroOpen" type="info" :closable="false" show-icon style="margin-bottom: 12px">
        <template #title>
          新流程：班级高频错题 → 教师选择知识点 → 生成图解内容方案 → 教师确认 → 生成图解图片 → 自动合成 PDF → 教师预览并下发 → 学生查看
        </template>
        <template #default>
          内容方案由内容规划模型（DeepSeek）真实生成；图片由图像生成模型逐张真实生成，失败会如实展示原因并支持单张重试。
        </template>
      </el-alert>

      <div class="kg-status-row">
        <el-tag :type="kgStatus?.contentPlannerConfigured ? 'success' : 'danger'">
          内容规划模型：{{ kgStatus?.contentPlannerConfigured ? '已配置' : '未配置' }}
        </el-tag>
        <el-tag :type="kgStatus?.imageModelConfigured ? 'success' : 'danger'">
          图像生成模型：{{ kgStatus?.imageModelConfigured ? '已配置' : '未配置' }}
        </el-tag>
        <el-tag :type="kgStatus?.imageGenerationReady ? 'success' : 'warning'">
          图片生成流程：{{ kgStatus?.imageGenerationReady ? '就绪' : '未就绪' }}
        </el-tag>
        <el-button type="primary" style="margin-left: auto" @click="openKgCreate">新建图解任务</el-button>
      </div>
      <el-alert
        v-if="kgStatus && !kgStatus.imageModelConfigured"
        type="warning"
        :closable="false"
        show-icon
        style="margin-top: 10px"
      >
        <template #title>{{ kgStatus.blockedReason }}</template>
        <template #default>
          现在可以创建图解任务并选择知识点，但在管理员配置图像生成模型之前，无法生成图片。
        </template>
      </el-alert>

      <el-table :data="kgTasks" empty-text="暂无图解任务，点击右上角「新建图解任务」创建" style="margin-top: 12px">
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column prop="title" label="标题" min-width="180" />
        <el-table-column prop="className" label="班级" width="120" />
        <el-table-column prop="knowledgeNames" label="知识点" min-width="160" show-overflow-tooltip />
        <el-table-column label="内容模型" width="130">
          <template #default="{ row }">{{ row.contentModelName || '-' }}</template>
        </el-table-column>
        <el-table-column label="图像模型" width="130">
          <template #default="{ row }">{{ row.imageModelName || '未配置' }}</template>
        </el-table-column>
        <el-table-column label="进度" width="90">
          <template #default="{ row }">{{ row.doneImageCount }}/{{ row.plannedImageCount }}</template>
        </el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="{ row }">{{ labelOf(kgTaskStatusLabels, row.status) }}</template>
        </el-table-column>
        <el-table-column label="下发" width="90">
          <template #default="{ row }">{{ labelOf(kgPublishStatusLabels, row.publishStatus) }}</template>
        </el-table-column>
        <el-table-column label="创建时间" width="165">
          <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="170" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openKgDetail(row)">流程管理</el-button>
            <el-button link type="danger" :disabled="row.status === 'GENERATING'" @click="doKgDelete(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
      <div class="table-footer">
        <el-pagination
          v-model:current-page="kgQuery.page"
          v-model:page-size="kgQuery.size"
          :total="kgTotal"
          layout="total, prev, pager, next"
          @current-change="loadKgTasks"
        />
      </div>
    </div>


    <!-- V2.11 M5：新建图解任务（第二步：支持班级高频错题快速选择知识点） -->
    <el-dialog v-model="kgCreateVisible" title="新建图解任务" width="640px" destroy-on-close>
      <el-form :model="kgForm" label-width="110px" label-position="left">
        <el-form-item label="来源班级" required>
          <el-select v-model="kgForm.classId" placeholder="请选择班级" style="width: 100%" @change="loadKgHot">
            <el-option v-for="item in myClassList" :key="item.id" :label="item.name" :value="item.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="高频错题">
          <div v-loading="kgHotLoading" class="kg-hot-box">
            <template v-if="kgHotItems.length">
              <el-tag
                v-for="item in kgHotItems"
                :key="item.knowledgeId"
                :type="kgForm.knowledgeIds.includes(item.knowledgeId) ? 'primary' : 'info'"
                class="kg-hot-tag"
                style="cursor: pointer"
                @click="toggleHotKnowledge(item)"
              >
                {{ item.knowledgeName }}（错 {{ item.wrongCount }} 次）
              </el-tag>
            </template>
            <span v-else class="muted" style="font-size: 12px">该班级暂无高频错题统计（需有已批改且未得满分的作答）</span>
          </div>
        </el-form-item>
        <el-form-item label="图解标题" required>
          <el-input v-model="kgForm.title" :maxlength="128" show-word-limit placeholder="请输入图解标题" />
        </el-form-item>
        <el-form-item label="知识点" required>
          <el-select
            v-if="knowledgeAvailable"
            v-model="kgForm.knowledgeIds"
            multiple
            filterable
            placeholder="请选择要图解的知识点（最多 10 个）"
            style="width: 100%"
          >
            <el-option v-for="item in knowledgeOptions" :key="item.id" :label="item.label" :value="item.id" />
          </el-select>
          <el-alert v-else type="warning" :closable="false" show-icon title="暂无可选知识点，请先在“知识点管理”维护知识点体系" />
        </el-form-item>
        <el-form-item label="选择 AI 模型（内容生成）">
          <el-select v-model="kgForm.contentModelId" class="model-select" clearable placeholder="文本类模型，用于生成图解内容方案" style="width: 100%">
            <el-option
              v-for="item in kgStatus?.contentPlannerOptions || []"
              :key="item.id"
              :label="item.name"
              :value="item.id"
              :title="item.modelId"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="选择 AI 模型（图像生成）">
          <el-select
            v-model="kgForm.imageModelId"
            class="model-select"
            clearable
            :disabled="!kgStatus?.imageModelOptions.length"
            placeholder="请选择图像生成模型"
            style="width: 100%"
          >
            <el-option
              v-for="item in kgStatus?.imageModelOptions || []"
              :key="item.id"
              :label="item.name"
              :value="item.id"
              :title="item.modelId"
            />
          </el-select>
          <div v-if="!kgStatus?.imageModelOptions.length" class="muted" style="font-size: 12px">
            尚未配置图像生成模型——请联系管理员在“系统配置 → 大模型配置”中添加 IMAGE 场景模型。
          </div>
        </el-form-item>
      </el-form>
      <el-alert type="info" :closable="false" show-icon style="margin-top: 12px">
        <template #title>
          创建后任务进入「待规划」状态；创建成功后在任务列表点击「流程管理」，依次完成：生成内容方案 → 确认 → 启动图片生成 → 下发。所有生成结果均来自后端真实模型调用，不会伪造。
        </template>
      </el-alert>
      <template #footer>
        <el-button @click="kgCreateVisible = false">取消</el-button>
        <el-button
          type="primary"
          :disabled="!kgForm.classId || !kgForm.title.trim() || !kgForm.knowledgeIds.length"
          :loading="kgCreating"
          @click="saveKgCreate"
        >
          创建
        </el-button>
      </template>
    </el-dialog>

    <!-- V2.11 M5 第二步：图解任务流程管理（方案 → 图片 → PDF → 下发）
         布局优化：大宽度自适应视口；左方案 55% / 右图片 45% 可拖动分隔线调整；
         长内容在各自栏内滚动；顶部信息与底部操作区可「展开工作区」临时收起；纯布局调整不重置任务 -->
    <el-dialog
      v-model="kgDetailVisible"
      :title="kgDetail ? `流程管理：${kgDetail.title}` : '流程管理'"
      modal-class="kg-detail-overlay"
      top="4vh"
      @close="closeKgDetail"
    >
      <div v-loading="kgDetailLoading" class="kg-detail-body">
        <el-descriptions v-if="kgDetail && !kgWorkspaceMode" :column="3" border size="small" class="kg-detail-head">
          <el-descriptions-item label="班级">{{ kgDetail.className }}</el-descriptions-item>
          <el-descriptions-item label="状态">
            <el-tag :type="kgDetail.status === 'COMPLETED' ? 'success' : kgDetail.status === 'GENERATING' ? 'primary' : kgDetail.status === 'FAILED' || kgDetail.status === 'PARTIAL' ? 'danger' : 'info'">
              {{ labelOf(kgTaskStatusLabels, kgDetail.status) }}
            </el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="下发状态">
            <el-tag :type="kgDetail.publishStatus === 'PUBLISHED' ? 'success' : 'info'">
              {{ labelOf(kgPublishStatusLabels, kgDetail.publishStatus) }}
            </el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="知识点" :span="2">{{ kgDetail.knowledgeNames }}</el-descriptions-item>
          <el-descriptions-item label="图片进度">
            {{ kgDetail.plannedImageCount ? `已完成 ${kgDetail.doneImageCount}/${kgDetail.plannedImageCount}` : '未开始' }}
          </el-descriptions-item>
          <el-descriptions-item label="内容模型">{{ kgDetail.contentModelName || '-' }}</el-descriptions-item>
          <el-descriptions-item label="图像模型" :span="2">{{ kgDetail.imageModelName || '未选择' }}</el-descriptions-item>
          <el-descriptions-item v-if="kgDetail.errorMsg" label="错误信息" :span="3">
            <el-text type="danger">{{ kgDetail.errorMsg }}</el-text>
          </el-descriptions-item>
        </el-descriptions>

        <AiSecurityPanel :checks="kgSecurityChecks" item-unit="张" title="图解安全检查" />

        <!-- 工作区工具条：展开工作区收起/恢复顶部与底部辅助区域 -->
        <div class="kg-workspace-bar">
          <el-tag v-if="kgWorkspaceMode && kgDetail" size="small" :type="kgDetail.status === 'GENERATING' ? 'primary' : 'info'">
            {{ labelOf(kgTaskStatusLabels, kgDetail.status) }} · 已完成 {{ kgDetail.doneImageCount }}/{{ kgDetail.plannedImageCount || '-' }}
          </el-tag>
          <span v-else class="muted" style="font-size: 12px">拖动中间分隔线可调整左右两栏宽度</span>
          <el-button size="small" :type="kgWorkspaceMode ? 'warning' : 'default'" plain @click="kgWorkspaceMode = !kgWorkspaceMode">
            {{ kgWorkspaceMode ? '退出展开' : '展开工作区' }}
          </el-button>
        </div>

        <template v-if="kgDetail">
          <!-- 中间区域左右布局：左「AI 内容生成方案」50%、右「AI 图片生成」50%，分隔线可拖动（左栏最小 480px）；小屏回退上下布局 -->
          <div ref="kgMidRef" class="kg-mid-layout">
            <!-- 左侧：AI 内容生成方案（标题/控件固定，方案内容在栏内滚动，确认按钮固定栏底部） -->
            <div class="kg-mid-col kg-mid-left" :style="{ width: kgSplitPercent + '%' }">
              <h4 class="kg-section-title">AI 内容生成方案</h4>
              <div class="kg-plan-controls">
                <span class="ai-model-label"><el-icon><Cpu /></el-icon> AI 模型</span>
                <el-select v-model="kgPlanForm.modelId" placeholder="默认内容规划模型" class="kg-model-select ai-model-select" :disabled="kgDetail.status === 'GENERATING'">
                  <el-option v-for="opt in kgStatus?.contentPlannerOptions || []" :key="opt.id" :label="opt.name" :value="opt.id" :title="opt.modelId" />
                </el-select>
                <el-input-number v-model="kgPlanForm.imageCount" :min="3" :max="8" :disabled="kgDetail.status === 'GENERATING'" />
                <span class="muted" style="font-size: 12px">张数（3-8）</span>
                <el-button type="primary" :loading="kgPlanLoading" :disabled="kgDetail.status === 'GENERATING'" @click="doKgGeneratePlan">
                  {{ kgPlanStored ? '重新生成方案' : '生成方案' }}
                </el-button>
                <el-tag v-if="kgPlanConfirmed" type="success">方案已确认（{{ kgDetail.plannedImageCount }} 张）</el-tag>
              </div>
              <el-alert v-if="kgDetail.status === 'PLANNING'" type="info" :closable="false" show-icon class="kg-inline-alert">
                <template #title>请先生成内容方案并确认，确认后才能启动图片生成。生成方案需要真实调用内容模型，约需 1-2 分钟。</template>
              </el-alert>
              <el-alert v-if="!kgPlanStored" type="info" :closable="false" show-icon class="kg-inline-alert">
                <template #title>尚未生成方案：点击「生成方案」由内容规划模型真实生成图解分页方案，生成后在此预览并确认。</template>
              </el-alert>

              <div v-if="kgPlanStored" class="kg-plan-body">
                <div class="kg-plan-preview">
                  <h3 class="kg-plan-title">{{ kgPlanStored.title }}</h3>
                  <p class="kg-plan-overview">{{ kgPlanStored.overview }}</p>
                  <el-table :data="kgPlanStored.pages" size="small" border class="kg-plan-table">
                    <el-table-column prop="seq" label="页序" width="48" align="center" />
                    <el-table-column prop="title" label="分页标题" />
                    <el-table-column prop="explain" label="讲解要点" />
                    <el-table-column prop="imagePrompt" label="图片提示词" />
                  </el-table>
                </div>
              </div>
              <div v-else class="kg-plan-body kg-col-empty">
                <span class="muted">生成方案后在此预览分页内容</span>
              </div>

              <!-- 确认方案按钮固定在左栏底部，不随内容滚动 -->
              <div class="kg-col-footer">
                <el-button v-if="kgPlanStored && !kgPlanConfirmed" type="success" @click="doKgConfirmPlan">确认方案</el-button>
                <span v-else-if="kgPlanConfirmed" class="muted" style="font-size: 12px">方案已确认，可在下方启动图片生成</span>
                <span v-else class="muted" style="font-size: 12px">生成方案后可确认并锁定图片数量</span>
              </div>
            </div>

            <!-- 可拖动分隔线 -->
            <div class="kg-splitter" title="拖动调整两栏宽度" @mousedown="onKgSplitterDown">
              <span class="kg-splitter-handle"></span>
            </div>

            <!-- 右侧：AI 图片生成（全部原图直接网格排列：3 张三列、6 张三列两行、栏窄时两列；不轮播、不缩略图导航） -->
            <div class="kg-mid-col kg-mid-right">
              <h4 class="kg-section-title">AI 图片生成{{ kgImgTotal ? `（共 ${kgImgTotal} 张）` : '' }}{{ kgDetail.status === 'GENERATING' ? '·生成中…' : '' }}</h4>
              <div class="kg-img-area">
                <template v-if="kgDetail.images.length">
                  <div class="kg-img-grid-wrap">
                    <div class="kg-image-grid">
                      <div v-for="img in kgDetail.images" :key="img.id" class="kg-image-card">
                        <div
                          class="kg-image-thumb"
                          :class="{ 'kg-image-clickable': !!kgImageUrls[img.id] }"
                          :title="kgImageUrls[img.id] ? '点击放大查看' : ''"
                          @click="openKgPreview(img.id)"
                        >
                          <img v-if="kgImageUrls[img.id]" :src="kgImageUrls[img.id]" :alt="`第 ${img.seq} 张 ${kgImageTitle(img)}`" />
                          <div v-else-if="img.status === 'RUNNING'" class="kg-image-placeholder">
                            <el-icon class="is-loading"><Loading /></el-icon>
                            <span>正在生成第 {{ img.seq }} 张…</span>
                          </div>
                          <div v-else-if="img.status === 'PENDING'" class="kg-image-placeholder">
                            <span>第 {{ img.seq }} 张排队中</span>
                          </div>
                          <div v-else-if="img.status === 'FAILED'" class="kg-image-placeholder kg-image-failed">
                            <el-icon><PictureFilled /></el-icon>
                            <span>生成失败</span>
                          </div>
                          <div v-else class="kg-image-placeholder">
                            <el-icon><Picture /></el-icon>
                          </div>
                        </div>
                        <div class="kg-image-meta">
                          <span class="kg-image-seq">P{{ img.seq }}</span>
                          <span class="kg-image-caption" :title="kgImageTitle(img)">{{ kgImageTitle(img) }}</span>
                          <el-tag size="small" :type="img.status === 'DONE' ? 'success' : img.status === 'RUNNING' ? 'primary' : img.status === 'FAILED' ? 'danger' : 'info'">
                            {{ labelOf(kgImageStatusLabels, img.status) }}
                          </el-tag>
                          <el-tooltip v-if="img.errorMsg" :content="img.errorMsg" placement="top">
                            <el-button size="small" type="danger" link>原因</el-button>
                          </el-tooltip>
                          <el-button
                            v-if="img.status === 'FAILED' && kgDetail.publishStatus !== 'PUBLISHED'"
                            size="small"
                            type="primary"
                            link
                            @click="doKgRetryImage(img.id)"
                          >
                            重试
                          </el-button>
                        </div>
                      </div>
                    </div>
                  </div>
                  <el-progress
                    v-if="kgDetail.status === 'GENERATING'"
                    :percentage="kgDetail.plannedImageCount ? Math.round((kgDetail.doneImageCount / kgDetail.plannedImageCount) * 100) : 0"
                    style="margin-top: 8px"
                  />
                </template>
                <!-- 尚无图片时按方案确认状态给出右侧门禁提示；已有图片则不重复提示 -->
                <template v-if="!kgDetail.images.length">
                  <el-alert v-if="!kgPlanConfirmed" type="warning" :closable="false" show-icon class="kg-inline-alert">
                    <template #title>请先在左侧确认 AI 内容生成方案</template>
                  </el-alert>
                  <el-alert v-else type="success" :closable="false" show-icon class="kg-inline-alert">
                    <template #title>方案已确认，可以开始 AI 图片生成（在下方「图片生成与下发」区域启动）</template>
                  </el-alert>
                </template>
              </div>
            </div>
          </div>

          <!-- 点击图片放大的查看器（页面已直接展示全部图片，此处仅用于查看细节） -->
          <el-image-viewer
            v-if="kgPreviewVisible && kgPreviewList.length"
            :url-list="kgPreviewList"
            :initial-index="kgPreviewIndex"
            teleported
            @close="kgPreviewVisible = false"
          />

          <!-- 底部图片生成与下发：主要按钮固定在此，不随内容滚动；展开工作区时临时收起 -->
          <template v-if="!kgWorkspaceMode">
            <h4 class="kg-section-title kg-bottom-title">图片生成与下发</h4>
            <div class="kg-publish-controls">
              <el-button v-if="kgCanGenerate" type="primary" @click="doKgStartGeneration">
                {{ kgDetail.images.length ? '继续生成' : '启动图片生成' }}
              </el-button>
              <el-tag v-if="kgDetail.status === 'GENERATING'" type="primary">AI 图片生成中，请稍候（进度自动刷新）</el-tag>
              <el-button v-if="kgDetail.pdfUrl" @click="doKgDownloadPdf">下载 PDF</el-button>
              <el-button v-if="kgCanRetryPdf" @click="doKgRetryPdf">重试合成 PDF</el-button>
              <el-button v-if="kgDetail.status === 'COMPLETED' && kgDetail.publishStatus === 'DRAFT'" type="success" @click="doKgPublish">
                下发给学生
              </el-button>
              <el-tag v-if="kgDetail.publishStatus === 'PUBLISHED'" type="success">已下发，学生端可见</el-tag>
            </div>
          </template>
        </template>
      </div>
      <template #footer>
        <el-button @click="closeKgDetail">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.kg-status-row {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

/* V2.11 M5 第二步：创建对话框高频错题标签 */
.kg-hot-box {
  width: 100%;
  min-height: 34px;
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
}

.kg-hot-tag {
  cursor: pointer;
  user-select: none;
}

/* 页面顶部流程说明折叠行 */
.kg-intro-row {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  margin-bottom: 4px;
}

.kg-intro-hint {
  font-size: 12px;
}

/* 流程管理对话框（布局优化：压缩留白） */
.kg-section-title {
  margin: 8px 0 6px;
  font-size: 15px;
  color: var(--el-text-color-primary);
  border-left: 3px solid var(--el-color-primary);
  padding-left: 8px;
}

.kg-section-title:first-child {
  margin-top: 0;
}

.kg-bottom-title {
  margin-top: 8px;
}

/* 对话框主体：自然高度（不设固定高度/max-height，无内部滚动）
   内容超出屏幕时由弹窗遮罩层提供唯一的自然纵向滚动 */
.kg-detail-body {
  display: flex;
  flex-direction: column;
  min-height: 0;
}

.kg-detail-head {
  margin-bottom: 6px;
  flex-shrink: 0;
}

/* 工作区工具条 */
.kg-workspace-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 6px;
  flex-shrink: 0;
}

/* 中间区域左右布局：左方案 50% + 分隔线 + 右图片；两栏顶部对齐，内容自然展开 */
.kg-mid-layout {
  display: flex;
  gap: 0;
  align-items: flex-start;
}

/* AI 模型选择器醒目化 */
.model-select :deep(.el-select__wrapper) {
  background: var(--el-color-primary-light-9);
  border: 1px solid var(--el-color-primary-light-5);
  font-weight: 600;
}

.kg-mid-col {
  display: flex;
  flex-direction: column;
  min-width: 0;
  min-height: 0;
}

/* 左栏（文字方案）最小宽度保证可读性：模型名称、标题、表格不因拖动或窄屏被挤压成窄条 */
.kg-mid-left {
  min-width: 480px;
  flex: 0 0 auto;
}

/* 右栏（图片预览）保持可用宽度，占满剩余空间 */
.kg-mid-right {
  min-width: 320px;
  flex: 1 1 0;
}

/* 模型选择器宽度足够展示完整模型名称 */
.kg-model-select {
  width: 260px;
}

/* 可拖动分隔线：纵向拉满两栏高度，便于拖动 */
.kg-splitter {
  flex: 0 0 14px;
  align-self: stretch;
  min-height: 120px;
  cursor: col-resize;
  display: flex;
  align-items: center;
  justify-content: center;
  touch-action: none;
}

.kg-splitter-handle {
  width: 4px;
  height: 48px;
  border-radius: 2px;
  background: var(--el-border-color);
  transition: background 0.2s;
}

.kg-splitter:hover .kg-splitter-handle,
.kg-splitter:active .kg-splitter-handle {
  background: var(--el-color-primary);
}

/* 左栏内容区：完整自然展开，无滚动条；表格单元格正常换行 */
.kg-plan-body {
  flex: 0 1 auto;
  padding-right: 4px;
}

/* 方案表格：单元格完整换行显示，不省略、不截断；表格自身不产生滚动 */
.kg-plan-table :deep(.el-table__cell .cell) {
  white-space: normal;
  word-break: break-word;
  overflow: visible;
  text-overflow: clip;
  line-height: 1.5;
}

.kg-col-empty {
  display: flex;
  align-items: center;
  justify-content: center;
  border: 1px dashed var(--el-border-color-lighter);
  border-radius: 6px;
  min-height: 120px;
}

/* 左栏底部：确认方案等主要按钮固定，不遮挡内容 */
.kg-col-footer {
  flex-shrink: 0;
  margin-top: 6px;
  padding-top: 6px;
  border-top: 1px solid var(--el-border-color-lighter);
  display: flex;
  align-items: center;
  gap: 10px;
  min-height: 32px;
}

.kg-inline-alert {
  margin: 6px 0;
  flex-shrink: 0;
}

@media (max-width: 1000px) {
  /* 小屏/空间不足回退上下布局：覆盖内联宽度，隐藏分隔线，内容自然展开 */
  .kg-mid-layout {
    flex-direction: column;
  }

  .kg-mid-col {
    width: 100% !important;
    min-width: 0 !important;
  }

  .kg-splitter {
    display: none;
  }

  .kg-plan-body {
    flex: none;
    width: 100%;
  }

  .kg-detail-body {
    min-height: 0;
  }
}

.kg-plan-controls {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.kg-plan-preview {
  margin-top: 8px;
}

.kg-plan-title {
  margin: 0 0 6px;
  font-size: 17px;
}

/* 方案简介：正常换行完整可读（不做单行截断；左栏宽度已保证可读） */
.kg-plan-overview {
  margin: 0 0 8px;
  color: var(--el-text-color-secondary);
  font-size: 13px;
  line-height: 1.5;
  word-break: break-word;
}

/* 右栏图片区域：内容自然展开，无滚动条、无裁切 */
.kg-img-area {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

/* 容器查询上下文：按右栏实际宽度决定列数（宽则三列、窄则两列） */
.kg-img-grid-wrap {
  container-type: inline-size;
  width: 100%;
}

/* 全部原图直接网格排列：默认三列（3 张三列一行，6 张三列两行） */
.kg-image-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 10px;
  align-items: start;
}

/* 右栏较窄时改两列，卡片随列宽自适应，不挤压左栏 */
@container (max-width: 580px) {
  .kg-image-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

/* 图片卡片：宽度随列宽自适应，高度由原图比例决定（不拉伸、不裁切） */
.kg-image-card {
  min-width: 0;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
  overflow: hidden;
  background: var(--el-bg-color);
}

/* 缩略区高度跟随原图实际比例，取消固定高度与超高灰块 */
.kg-image-thumb {
  width: 100%;
  line-height: 0;
  background: var(--el-fill-color-light);
}

.kg-image-thumb img {
  display: block;
  width: 100%;
  height: auto;
}

/* 未生成/生成中/失败占位：紧凑小块，不撑高卡片 */
.kg-image-placeholder {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 6px;
  padding: 18px 8px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
  line-height: 1.4;
}

.kg-image-failed {
  color: var(--el-color-danger);
}

/* 图片下方信息：页码 + 标题 + 真实状态 + 必要操作（简洁，窄时自动换行） */
.kg-image-meta {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
  padding: 4px 6px;
  border-top: 1px solid var(--el-border-color-lighter);
}

.kg-image-seq {
  flex: 0 0 auto;
  font-size: 12px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}

.kg-image-caption {
  flex: 1 1 auto;
  min-width: 0;
  font-size: 12px;
  color: var(--el-text-color-regular);
  white-space: normal;
  word-break: break-word;
}

.kg-image-clickable {
  cursor: zoom-in;
}

.kg-publish-controls {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  flex-shrink: 0;
}
</style>

<!-- 流程管理对话框宽度需作用到 teleport 渲染的遮罩层，使用全局样式（modal-class） -->
<style>
/* 接近全屏的弹窗，四周仅留少量边距；内容超出时由遮罩层提供唯一自然纵向滚动（背景页面已锁定） */
.kg-detail-overlay .el-dialog {
  width: calc(100vw - 32px) !important;
  max-width: 1840px !important;
  margin-top: 2vh !important;
  margin-bottom: 2vh !important;
}

.kg-detail-overlay .el-dialog__body {
  padding: 10px 16px 6px;
  overflow: visible;
  display: flex;
  flex-direction: column;
}
</style>
