<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { myClasses } from '@/api/admin'
import { myReport } from '@/api/analytics'
import { pageAssignments } from '@/api/assignments'
import type { AssignmentItem, MyClass, StudentReport } from '@/types/api'
import { formatDateTime, labelOf, percent, assignmentStatusLabels } from '@/utils/format'

const router = useRouter()
const classes = ref<MyClass[]>([])
const report = ref<StudentReport | null>(null)
const assignments = ref<AssignmentItem[]>([])

async function load() {
  const [classList, reportData, assignmentPage] = await Promise.all([
    myClasses(),
    myReport({}).catch(() => null),
    pageAssignments({ page: 1, size: 5, status: 'PUBLISHED' })
  ])
  classes.value = classList
  report.value = reportData
  assignments.value = assignmentPage.list
}

onMounted(load)
</script>

<template>
  <div class="page">
    <h2 class="page-title">学习工作台</h2>

    <div class="panel">
      <div class="greeting">你好，坚持每天进步一点点。</div>
      <div class="class-chips">
        <span class="muted">我的班级：</span>
        <el-tag v-for="item in classes" :key="item.id" type="info" class="class-tag">
          {{ item.name }}（{{ item.grade }}）
        </el-tag>
        <span v-if="!classes.length" class="muted">暂未加入班级，请联系管理员</span>
      </div>
    </div>

    <div class="stat-grid">
      <div class="stat-card">
        <div class="label">累计作答</div>
        <div class="value">{{ report?.totalAnswers ?? 0 }}</div>
      </div>
      <div class="stat-card">
        <div class="label">错题数量</div>
        <div class="value">{{ report?.wrongAnswers ?? 0 }}</div>
      </div>
      <div class="stat-card">
        <div class="label">错误率</div>
        <div class="value">{{ report ? percent(report.errorRate) : '-' }}</div>
      </div>
      <div class="stat-card">
        <div class="label">待完成作业</div>
        <div class="value">{{ assignments.length }}</div>
      </div>
    </div>

    <div class="panel">
      <div class="panel-head">
        <span>待完成作业</span>
        <el-button link type="primary" @click="router.push('/student/assignments')">查看全部</el-button>
      </div>
      <el-table :data="assignments" empty-text="暂无待完成作业">
        <el-table-column prop="title" label="作业标题" min-width="200" />
        <el-table-column prop="className" label="班级" width="140" />
        <el-table-column label="截止时间" width="170">
          <template #default="{ row }">{{ formatDateTime(row.dueAt) }}</template>
        </el-table-column>
        <el-table-column label="状态" width="100">
          <template #default="{ row }">{{ labelOf(assignmentStatusLabels, row.status) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="100">
          <template #default="{ row }">
            <el-button link type="primary" @click="router.push(`/student/assignments/${row.id}`)">
              去作答
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <div class="panel">
      <div class="panel-head">快捷入口</div>
      <el-space wrap>
        <el-button @click="router.push('/student/wrong-questions')">错题本</el-button>
        <el-button @click="router.push('/student/chat')">智能答疑</el-button>
        <el-button @click="router.push('/student/microcourses')">AI 知识图解</el-button>
        <el-button @click="router.push('/student/report')">学情报告</el-button>
      </el-space>
    </div>
  </div>
</template>

<style scoped>
.greeting {
  font-size: 18px;
  font-weight: 600;
  margin-bottom: 12px;
}

.class-chips {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.class-tag {
  margin-right: 4px;
}

.panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-weight: 600;
  margin-bottom: 12px;
}
</style>
