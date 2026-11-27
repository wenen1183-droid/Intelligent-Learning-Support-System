<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { classReport, exportClassReport } from '@/api/analytics'
import { myClasses } from '@/api/admin'
import type { ClassReport, MyClass } from '@/types/api'
import { percent } from '@/utils/format'

const loading = ref(false)
const classes = ref<MyClass[]>([])
const report = ref<ClassReport | null>(null)
const range = ref<[string, string] | null>(null)
const query = reactive({ classId: null as number | null, subject: '' })

async function load() {
  if (!query.classId) {
    ElMessage.warning('请先选择班级')
    return
  }
  loading.value = true
  try {
    report.value = await classReport(query.classId, {
      subject: query.subject || undefined,
      startDate: range.value?.[0],
      endDate: range.value?.[1]
    })
  } finally {
    loading.value = false
  }
}

async function exportCsv() {
  if (!query.classId) {
    ElMessage.warning('请先选择班级')
    return
  }
  try {
    await ElMessageBox.confirm(
      '导出范围：本班已批改学情（按当前学科与日期筛选）。'
        + '学生以匿名编号 S001… 表示，姓名脱敏为「首字***」，不含学号与账号。是否继续？',
      '导出确认',
      { confirmButtonText: '导出 CSV', cancelButtonText: '取消', type: 'info' }
    )
  } catch {
    return
  }
  const response = await exportClassReport(query.classId, {
    subject: query.subject || undefined,
    startDate: range.value?.[0],
    endDate: range.value?.[1]
  })
  const blob = new Blob([response.data], { type: 'text/csv;charset=utf-8' })
  const url = window.URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = `班级学情-去标识-${query.classId}.csv`
  link.click()
  window.URL.revokeObjectURL(url)
  ElMessage.success('已导出去标识学情明细')
}

onMounted(async () => {
  classes.value = await myClasses()
  if (classes.value.length) {
    query.classId = classes.value[0].id
    await load()
  }
})
</script>

<template>
  <div class="page">
    <h2 class="page-title">班级学情</h2>

    <div class="panel">
      <div class="filters">
        <el-select v-model="query.classId" placeholder="选择班级">
          <el-option v-for="item in classes" :key="item.id" :label="item.name" :value="item.id" />
        </el-select>
        <el-input v-model="query.subject" placeholder="学科（可空）" clearable />
        <el-date-picker
          v-model="range"
          type="daterange"
          value-format="YYYY-MM-DD"
          start-placeholder="开始日期"
          end-placeholder="结束日期"
        />
        <el-button type="primary" @click="load">生成报表</el-button>
        <el-button @click="exportCsv">导出 CSV</el-button>
      </div>

      <div v-loading="loading">
        <template v-if="report">
          <div class="stat-grid">
            <div class="stat-card">
              <div class="label">班级人数</div>
              <div class="value">{{ report.studentCount }}</div>
            </div>
            <div class="stat-card">
              <div class="label">总作答数</div>
              <div class="value">{{ report.totalAnswers }}</div>
            </div>
            <div class="stat-card">
              <div class="label">错题数</div>
              <div class="value">{{ report.wrongAnswers }}</div>
            </div>
            <div class="stat-card">
              <div class="label">错误率</div>
              <div class="value">{{ percent(report.errorRate) }}</div>
            </div>
          </div>

          <h3>知识点掌握情况</h3>
          <el-table :data="report.knowledgeStats" empty-text="暂无数据">
            <el-table-column prop="name" label="知识点" min-width="180" />
            <el-table-column prop="totalCount" label="作答数" width="100" />
            <el-table-column prop="wrongCount" label="错误数" width="100" />
            <el-table-column label="错误率" width="120">
              <template #default="{ row }">{{ percent(row.errorRate) }}</template>
            </el-table-column>
          </el-table>

          <h3 style="margin-top: 24px">薄弱知识点</h3>
          <el-table :data="report.weakPoints" empty-text="暂无薄弱点">
            <el-table-column prop="name" label="知识点" min-width="180" />
            <el-table-column label="错误率" width="120">
              <template #default="{ row }">{{ percent(row.errorRate) }}</template>
            </el-table-column>
          </el-table>

          <h3 style="margin-top: 24px">高频错题</h3>
          <el-table :data="report.hotWrongQuestions" empty-text="暂无高频错题">
            <el-table-column prop="questionId" label="题目 ID" width="100" />
            <el-table-column prop="stem" label="题干" min-width="280" show-overflow-tooltip />
            <el-table-column prop="wrongCount" label="错误人次" width="100" />
            <el-table-column prop="totalCount" label="作答人次" width="100" />
            <el-table-column label="错误率" width="120">
              <template #default="{ row }">{{ percent(row.errorRate) }}</template>
            </el-table-column>
          </el-table>
        </template>
        <el-empty v-else description="请选择班级并生成报表" />
      </div>
    </div>
  </div>
</template>
