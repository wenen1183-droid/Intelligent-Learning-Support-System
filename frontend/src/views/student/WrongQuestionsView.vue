<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { pageWrongQuestions } from '@/api/assignments'
import { knowledgeTree } from '@/api/knowledge'
import type { KnowledgeNode, WrongQuestion } from '@/types/api'
import { formatDateTime, questionTypeLabel } from '@/utils/format'

const loading = ref(false)
const list = ref<WrongQuestion[]>([])
const total = ref(0)
const tree = ref<KnowledgeNode[]>([])
const query = reactive({ page: 1, size: 10, knowledgeId: null as number | null })

const knowledgeOptions = computed(() => {
  const result: { id: number; label: string }[] = []
  const walk = (nodes: KnowledgeNode[], prefix: string) => {
    nodes.forEach((node) => {
      result.push({ id: node.id, label: `${prefix}${node.name}` })
      if (node.children?.length) walk(node.children, `${prefix}　`)
    })
  }
  walk(tree.value, '')
  return result
})

async function load() {
  loading.value = true
  try {
    const data = await pageWrongQuestions({
      page: query.page,
      size: query.size,
      knowledgeId: query.knowledgeId || undefined
    })
    list.value = data.list
    total.value = data.total
  } finally {
    loading.value = false
  }
}

async function init() {
  tree.value = await knowledgeTree()
  await load()
}

onMounted(init)
</script>

<template>
  <div class="page">
    <h2 class="page-title">错题本</h2>

    <div class="panel">
      <div class="filters">
        <el-select
          v-model="query.knowledgeId"
          placeholder="全部知识点"
          filterable
          clearable
          @change="query.page = 1; load()"
        >
          <el-option
            v-for="item in knowledgeOptions"
            :key="item.id"
            :label="item.label"
            :value="item.id"
          />
        </el-select>
        <el-button type="primary" @click="load">查询</el-button>
      </div>

      <el-table v-loading="loading" :data="list" empty-text="暂无错题，继续保持">
        <el-table-column prop="stem" label="题干" min-width="260">
          <template #default="{ row }">
            <div class="stem">{{ row.stem }}</div>
          </template>
        </el-table-column>
        <el-table-column label="题型" width="120">
          <template #default="{ row }">{{ questionTypeLabel(row.questionType) }}</template>
        </el-table-column>
        <el-table-column prop="lastAnswer" label="上次作答" width="180" />
        <el-table-column label="得分" width="100">
          <template #default="{ row }">{{ row.score ?? '-' }} / {{ row.maxScore }}</template>
        </el-table-column>
        <el-table-column label="作答时间" width="170">
          <template #default="{ row }">{{ formatDateTime(row.answeredAt) }}</template>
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

<style scoped>
.stem {
  max-height: 72px;
  overflow: hidden;
}
</style>
