<script setup lang="ts">
/**
 * 通用「AI 任务进度面板」：AI 批改与 AI 出题共用同一套卡片、状态标签与间距规范。
 * 只负责展示传入的真实任务/条目状态，不轮询、不伪造进度。
 */
import { Clock, CircleCheck, CircleClose, Loading, WarningFilled } from '@element-plus/icons-vue'
import type { AiTaskCardView, AiTaskStatusType } from './aiTaskTypes'

const props = defineProps<{
  /** 已处理数量（真实结果） */
  summaryDone: number
  /** 总数量（来自实际请求） */
  summaryTotal: number
  /** 数量单位，如「题」 */
  unit?: string
  /** 当前整体状态文字 */
  summaryStatusText?: string
  summaryStatusType?: AiTaskStatusType
  summaryBusy?: boolean
  /** 补充说明（如实描述进度来源/限制） */
  summaryNote?: string
  tasks: AiTaskCardView[]
  /** 空任务时展示的文案 */
  emptyText?: string
}>()

const emit = defineEmits<{ (e: 'retry', key: string | number): void }>()

/** 状态图标：颜色之外再用图标与文字区分状态，避免只依赖颜色 */
function iconOf(type: AiTaskStatusType, busy?: boolean) {
  if (busy) return Loading
  if (type === 'success') return CircleCheck
  if (type === 'danger') return CircleClose
  if (type === 'warning') return WarningFilled
  return Clock
}
</script>

<template>
  <div class="ai-task-panel">
    <!-- 顶部进度摘要：已处理 X / N -->
    <div class="ai-task-summary">
      <div class="ai-task-summary-main">
        <span class="ai-task-summary-count">
          已处理 <b>{{ summaryDone }}</b> / {{ summaryTotal }} {{ unit || '题' }}
        </span>
        <el-tag
          v-if="summaryStatusText"
          size="small"
          :type="summaryStatusType || 'info'"
          effect="light"
        >
          <el-icon :class="{ 'is-loading': summaryBusy }"><component :is="iconOf(summaryStatusType || 'info', summaryBusy)" /></el-icon>
          {{ summaryStatusText }}
        </el-tag>
      </div>
      <div v-if="summaryNote" class="ai-task-summary-note">{{ summaryNote }}</div>
    </div>

    <div v-for="task in tasks" :key="task.key" class="ai-task-card">
      <div class="ai-task-card-head">
        <span class="ai-task-card-title">{{ task.title }}</span>
        <span v-if="task.subtitle" class="ai-task-card-sub">{{ task.subtitle }}</span>
        <el-tag size="small" :type="task.statusType">
          <el-icon :class="{ 'is-loading': task.busy }"><component :is="iconOf(task.statusType, task.busy)" /></el-icon>
          {{ task.statusText }}
        </el-tag>
        <span v-if="task.progressText" class="ai-task-card-progress">{{ task.progressText }}</span>
      </div>
      <div
        v-for="item in task.items"
        :key="item.key"
        :id="`ai-task-item-${item.key}`"
        class="ai-task-item"
      >
        <span class="ai-task-item-seq">{{ item.seq }}.</span>
        <span v-if="item.typeLabel" class="ai-task-item-type">{{ item.typeLabel }}</span>
        <el-tag size="small" :type="item.statusType" class="ai-task-item-tag">
          <el-icon :class="{ 'is-loading': item.busy }"><component :is="iconOf(item.statusType, item.busy)" /></el-icon>
          {{ item.statusText }}
        </el-tag>
        <el-button
          v-if="item.retryable"
          link
          type="primary"
          size="small"
          @click="emit('retry', item.key)"
        >重试</el-button>
        <div v-if="item.preview" class="ai-task-item-preview">{{ item.preview }}</div>
      </div>
    </div>

    <div v-if="!tasks.length" class="ai-task-empty">{{ emptyText || '暂无任务' }}</div>

    <div v-if="$slots.footer" class="ai-task-footer">
      <slot name="footer" />
    </div>
  </div>
</template>

<style scoped>
.ai-task-panel {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

/* 顶部进度摘要 */
.ai-task-summary {
  border: 1px solid var(--el-color-primary-light-7);
  background: var(--el-color-primary-light-9);
  border-radius: 6px;
  padding: 10px 12px;
}

.ai-task-summary-main {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  font-size: 14px;
  color: var(--el-text-color-primary);
}

.ai-task-summary-count b {
  font-size: 16px;
  color: var(--el-color-primary);
}

.ai-task-summary-note {
  margin-top: 4px;
  font-size: 12px;
  line-height: 1.5;
  color: var(--el-text-color-secondary);
}

/* 任务卡片 */
.ai-task-card {
  border: 1px solid var(--el-border-color-light);
  border-radius: 6px;
  padding: 10px 12px;
}

.ai-task-card-head {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  margin-bottom: 6px;
}

.ai-task-card-title {
  font-weight: 600;
  font-size: 14px;
  color: var(--el-text-color-primary);
}

.ai-task-card-sub {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.ai-task-card-progress {
  margin-left: auto;
  font-weight: 600;
  font-size: 13px;
}

/* 单条任务项 */
.ai-task-item {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  padding: 5px 0;
  border-bottom: 1px dashed var(--el-border-color-lighter);
}

.ai-task-item:last-child {
  border-bottom: none;
}

.ai-task-item-seq {
  width: 28px;
  text-align: right;
  flex: 0 0 auto;
}

.ai-task-item-type {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  flex: 0 0 auto;
}

.ai-task-item-tag {
  flex: 0 0 auto;
  max-width: 100%;
}

.ai-task-item-preview {
  width: 100%;
  padding-left: 36px;
  font-size: 12px;
  line-height: 1.5;
  color: var(--el-text-color-secondary);
  display: -webkit-box;
  -webkit-line-clamp: 2;
  line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.ai-task-empty {
  padding: 24px 0;
  text-align: center;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}

/* 面板底部操作区 */
.ai-task-footer {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  padding-top: 4px;
}

/* 窄屏适配：条目内容可换行，不溢出 */
@media (max-width: 640px) {
  .ai-task-card-progress {
    margin-left: 0;
  }

  .ai-task-item-preview {
    padding-left: 0;
  }
}
</style>
