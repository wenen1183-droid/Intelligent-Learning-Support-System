<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { myReport } from '@/api/analytics'
import type { StudentReport } from '@/types/api'
import { percent } from '@/utils/format'

const loading = ref(false)
const report = ref<StudentReport | null>(null)
const range = ref<[string, string] | null>(null)
const query = reactive({ subject: '' })

async function load() {
  loading.value = true
  try {
    report.value = await myReport({
      subject: query.subject || undefined,
      startDate: range.value?.[0],
      endDate: range.value?.[1]
    })
  } finally {
    loading.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="page">
    <h2 class="page-title">个人学情报告</h2>

    <div class="panel">
      <div class="filters">
        <el-input v-model="query.subject" placeholder="学科（如数学）" clearable />
        <el-date-picker
          v-model="range"
          type="daterange"
          value-format="YYYY-MM-DD"
          start-placeholder="开始日期"
          end-placeholder="结束日期"
        />
        <el-button type="primary" @click="load">生成报告</el-button>
      </div>

      <div v-loading="loading">
        <template v-if="report">
          <div class="stat-grid">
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
            <div class="stat-card">
              <div class="label">薄弱知识点</div>
              <div class="value">{{ report.weakPoints.length }}</div>
            </div>
          </div>

          <el-alert
            v-if="report.advice"
            :title="report.advice"
            type="success"
            :closable="false"
            show-icon
            style="margin-bottom: 16px"
          />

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

          <h3 style="margin-top: 24px">错因分布</h3>
          <el-table :data="report.errorTagDistribution" empty-text="暂无错因数据">
            <el-table-column prop="name" label="错因" min-width="180" />
            <el-table-column prop="code" label="编码" width="140" />
            <el-table-column prop="count" label="次数" width="100" />
          </el-table>

          <h3 style="margin-top: 24px">前置知识缺口</h3>
          <el-table :data="report.prerequisiteGaps" empty-text="暂无缺口">
            <el-table-column prop="name" label="知识点" min-width="180" />
            <el-table-column label="错误率" width="120">
              <template #default="{ row }">{{ percent(row.errorRate) }}</template>
            </el-table-column>
          </el-table>

          <div v-if="report.recommendedQuestionIds.length" class="muted" style="margin-top: 16px">
            推荐练习题目 ID：{{ report.recommendedQuestionIds.join('、') }}
          </div>
        </template>
        <el-empty v-else description="暂无学情数据" />
      </div>
    </div>
  </div>
</template>
