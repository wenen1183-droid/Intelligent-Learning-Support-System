<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { myClasses } from '@/api/admin'
import { pageAssignments } from '@/api/assignments'
import type { AssignmentItem, MyClass } from '@/types/api'
import { assignmentStatusLabels, formatDateTime, labelOf } from '@/utils/format'

const router = useRouter()
const loading = ref(false)
const list = ref<AssignmentItem[]>([])
const total = ref(0)
const classes = ref<MyClass[]>([])
const query = reactive({ page: 1, size: 10, status: '', classId: null as number | null })

async function load() {
  loading.value = true
  try {
    const data = await pageAssignments({
      page: query.page,
      size: query.size,
      status: query.status || undefined,
      classId: query.classId || undefined
    })
    list.value = data.list
    total.value = data.total
  } finally {
    loading.value = false
  }
}

async function init() {
  classes.value = await myClasses()
  await load()
}

onMounted(init)
</script>

<template>
  <div class="page">
    <h2 class="page-title">我的作业</h2>

    <div class="panel">
      <div class="filters">
        <el-select v-model="query.classId" placeholder="全部班级" clearable @change="query.page = 1; load()">
          <el-option v-for="item in classes" :key="item.id" :label="item.name" :value="item.id" />
        </el-select>
        <el-select v-model="query.status" placeholder="全部状态" clearable @change="query.page = 1; load()">
          <el-option label="已发布" value="PUBLISHED" />
          <el-option label="已关闭" value="CLOSED" />
        </el-select>
        <el-button type="primary" @click="load">查询</el-button>
      </div>

      <el-table v-loading="loading" :data="list" empty-text="暂无作业">
        <el-table-column prop="title" label="作业标题" min-width="220" />
        <el-table-column prop="className" label="班级" width="150" />
        <el-table-column label="开始时间" width="170">
          <template #default="{ row }">{{ formatDateTime(row.startAt) }}</template>
        </el-table-column>
        <el-table-column label="截止时间" width="170">
          <template #default="{ row }">{{ formatDateTime(row.dueAt) }}</template>
        </el-table-column>
        <el-table-column prop="questionCount" label="题目数" width="90" />
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="row.status === 'PUBLISHED' ? 'success' : 'info'" size="small">
              {{ labelOf(assignmentStatusLabels, row.status) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="100">
          <template #default="{ row }">
            <el-button link type="primary" @click="router.push(`/student/assignments/${row.id}`)">
              查看/作答
            </el-button>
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
  </div>
</template>
