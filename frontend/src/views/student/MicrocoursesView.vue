<script setup lang="ts">
import { onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { downloadStudentKgImage, downloadStudentKgPdf, studentKgPage, studentKgView } from '@/api/knowledgeGraph'
import type { StudentKnowledgeGraphDetail, StudentKnowledgeGraphItem } from '@/types/api'
import { formatDateTime } from '@/utils/format'
import { ApiError } from '@/api/request'
import { showSecurityErrorDialog } from '@/composables/useSecurityNotice'

// ====== V2.11 M5 第二步：教师下发的知识图解（本班已下发列表 + 详情查看） ======
const kgLoading = ref(false)
const kgList = ref<StudentKnowledgeGraphItem[]>([])
const kgTotal = ref(0)
const kgQuery = reactive({ page: 1, size: 5 })
const kgDetailVisible = ref(false)
const kgDetailLoading = ref(false)
const kgDetail = ref<StudentKnowledgeGraphDetail | null>(null)
// 图片本地预览（blob URL，通过后端代理下载，不暴露供应商链接）
const kgImageUrls = ref<Record<number, string>>({})

async function loadKgList() {
  kgLoading.value = true
  try {
    const data = await studentKgPage(kgQuery.page, kgQuery.size)
    kgList.value = data.list
    kgTotal.value = data.total
  } finally {
    kgLoading.value = false
  }
}

function releaseKgImages() {
  Object.values(kgImageUrls.value).forEach((url) => URL.revokeObjectURL(url))
  kgImageUrls.value = {}
}

async function loadKgImage(imageId: number) {
  if (kgImageUrls.value[imageId]) return
  try {
    const resp = await downloadStudentKgImage(imageId)
    kgImageUrls.value[imageId] = URL.createObjectURL(resp.data)
  } catch {
    // 单张图片加载失败不中断查看，占位即可
  }
}

async function openKgDetail(row: StudentKnowledgeGraphItem) {
  kgDetailVisible.value = true
  kgDetailLoading.value = true
  releaseKgImages()
  try {
    kgDetail.value = await studentKgView(row.id)
    kgDetail.value.pages.forEach((page) => {
      if (page.imageId) void loadKgImage(page.imageId)
    })
  } finally {
    kgDetailLoading.value = false
  }
}

function closeKgDetail() {
  releaseKgImages()
  kgDetailVisible.value = false
}

async function downloadPdf() {
  if (!kgDetail.value) return
  try {
    const resp = await downloadStudentKgPdf(kgDetail.value.id)
    const url = URL.createObjectURL(resp.data)
    const anchor = document.createElement('a')
    anchor.href = url
    anchor.download = `知识图解-${kgDetail.value.title}.pdf`
    document.body.appendChild(anchor)
    anchor.click()
    document.body.removeChild(anchor)
    URL.revokeObjectURL(url)
  } catch (err) {
    // 资源归属/权限校验失败：明确提示并提供返回图解列表
    if (err instanceof ApiError) {
      showSecurityErrorDialog(err, {
        onBackToList: () => {
          closeKgDetail()
          void loadKgList()
        }
      })
    }
  }
}

onMounted(() => {
  void loadKgList()
})

onBeforeUnmount(() => {
  releaseKgImages()
})
</script>

<template>
  <div class="page">
    <h2 class="page-title">AI 知识图解</h2>

    <el-alert type="info" :closable="false" show-icon style="margin-bottom: 12px">
      <template #title>
        知识图解：教师将针对班级高频错题生成图解内容并下发，下发后在此展示。
      </template>
    </el-alert>

    <!-- V2.11 M5 第二步：教师下发的知识图解 -->
    <div class="panel">
      <el-table v-loading="kgLoading" :data="kgList" empty-text="教师尚未下发知识图解，下发后将在此显示">
        <el-table-column prop="title" label="标题" min-width="220" />
        <el-table-column prop="className" label="班级" width="120" />
        <el-table-column prop="knowledgeNames" label="知识点" min-width="180" show-overflow-tooltip />
        <el-table-column prop="imageCount" label="图片数" width="90" />
        <el-table-column prop="publishedAt" label="下发时间" width="170">
          <template #default="{ row }">{{ formatDateTime(row.publishedAt) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="100">
          <template #default="{ row }">
            <el-button link type="primary" @click="openKgDetail(row)">查看</el-button>
          </template>
        </el-table-column>
      </el-table>
      <div class="table-footer">
        <el-pagination
          v-model:current-page="kgQuery.page"
          v-model:page-size="kgQuery.size"
          :total="kgTotal"
          layout="total, prev, pager, next"
          @current-change="loadKgList"
        />
      </div>
    </div>

    <!-- 知识图解详情（逐页图片 + 讲解） -->
    <el-dialog v-model="kgDetailVisible" :title="kgDetail ? kgDetail.title : '知识图解'" width="820px" @close="closeKgDetail">
      <div v-loading="kgDetailLoading">
        <template v-if="kgDetail">
          <el-descriptions :column="2" border size="small" style="margin-bottom: 16px">
            <el-descriptions-item label="班级">{{ kgDetail.className }}</el-descriptions-item>
            <el-descriptions-item label="知识点">{{ kgDetail.knowledgeNames }}</el-descriptions-item>
          </el-descriptions>
          <el-alert v-if="kgDetail.overview" type="info" :closable="false" show-icon style="margin-bottom: 16px">
            <template #title>{{ kgDetail.overview }}</template>
          </el-alert>

          <div class="kg-page-list">
            <div v-for="page in kgDetail.pages" :key="page.seq" class="kg-page-card">
              <h4 class="kg-page-title">第 {{ page.seq }} 页：{{ page.title }}</h4>
              <div class="kg-page-thumb">
                <img v-if="kgImageUrls[page.imageId]" :src="kgImageUrls[page.imageId]" :alt="page.title" />
                <div v-else class="kg-page-placeholder">图片加载中…</div>
              </div>
              <p class="kg-page-explain">{{ page.explain }}</p>
            </div>
          </div>
        </template>
      </div>
      <template #footer>
        <el-button v-if="kgDetail?.pdfAvailable" type="primary" @click="downloadPdf">下载完整 PDF</el-button>
        <el-button @click="closeKgDetail">关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
/* 知识图解详情 */
.kg-page-list {
  display: flex;
  flex-direction: column;
  gap: 20px;
}

.kg-page-card {
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
  padding: 12px 16px;
}

.kg-page-title {
  margin: 0 0 10px;
  font-size: 15px;
}

.kg-page-thumb {
  background: var(--el-fill-color-light);
  border-radius: 6px;
  overflow: hidden;
  margin-bottom: 10px;
}

.kg-page-thumb img {
  width: 100%;
  max-height: 420px;
  object-fit: contain;
  background: #fff;
  cursor: zoom-in;
  display: block;
}

.kg-page-placeholder {
  height: 200px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}

.kg-page-explain {
  margin: 0;
  font-size: 13px;
  color: var(--el-text-color-regular);
  line-height: 1.7;
}
</style>
