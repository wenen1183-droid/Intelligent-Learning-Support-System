<script setup lang="ts">
import { computed, ref } from 'vue'
import { CircleCheck, CircleClose, Clock, InfoFilled, Loading, WarningFilled } from '@element-plus/icons-vue'
import type { AiSecurityCheckItem } from '@/types/api'

const props = withDefaults(
  defineProps<{
    checks: AiSecurityCheckItem[]
    /** 任务内序号单位：题 / 张 / 项 / 次 */
    itemUnit?: string
    title?: string
  }>(),
  { itemUnit: '题', title: '安全检查' }
)

const expanded = ref(false)

const statusStyle: Record<string, { type: 'success' | 'warning' | 'danger' | 'info'; icon: any }> = {
  PASS: { type: 'success', icon: CircleCheck },
  MASKED: { type: 'warning', icon: WarningFilled },
  BLOCKED: { type: 'danger', icon: CircleClose },
  REVIEW: { type: 'warning', icon: WarningFilled },
  FAILED: { type: 'danger', icon: CircleClose },
  PENDING: { type: 'info', icon: Clock },
  SKIPPED: { type: 'info', icon: InfoFilled }
}

/** 安全检查（排除模型调用等流程记录），用于通过数与整体状态 */
const securityChecks = computed(() => (props.checks || []).filter((check) => !check.flowRecord))
const flowCount = computed(() => (props.checks || []).filter((check) => check.flowRecord).length)

const summary = computed(() => {
  const list = securityChecks.value
  if (!list.length) {
    return props.checks?.length
      ? { label: '仅流程记录', type: 'info' as const, icon: InfoFilled }
      : { label: '暂无检查记录', type: 'info' as const, icon: InfoFilled }
  }
  if (list.some((c) => c.status === 'BLOCKED')) {
    return { label: '已拦截', type: 'danger' as const, icon: CircleClose }
  }
  if (list.some((c) => c.status === 'REVIEW')) {
    return { label: '待人工复核', type: 'warning' as const, icon: WarningFilled }
  }
  if (list.some((c) => c.status === 'FAILED')) {
    return { label: '检查失败', type: 'danger' as const, icon: CircleClose }
  }
  if (list.some((c) => c.status === 'PENDING')) {
    return { label: '检查中', type: 'info' as const, icon: Loading }
  }
  if (list.every((c) => c.status === 'SKIPPED')) {
    return { label: '未执行', type: 'info' as const, icon: InfoFilled }
  }
  if (list.some((c) => c.status === 'MASKED')) {
    return { label: '已脱敏', type: 'warning' as const, icon: WarningFilled }
  }
  return { label: '检查通过', type: 'success' as const, icon: CircleCheck }
})

/** 仅统计真实执行的安全检查；流程记录单独显示，不重复计入通过数 */
const counts = computed(() => {
  const result: Record<string, number> = {}
  for (const check of securityChecks.value) {
    result[check.status] = (result[check.status] || 0) + 1
  }
  return result
})

function typeOf(status: string) {
  return statusStyle[status]?.type || 'info'
}

function iconOf(status: string) {
  return statusStyle[status]?.icon || InfoFilled
}

function categoryClass(category: string | null) {
  return `cat-${(category || 'UNKNOWN').toLowerCase()}`
}

/** 检查范围：任务级/第 N 张/发布前等信息放到第三行，不占据主标题 */
function scopeOf(check: AiSecurityCheckItem) {
  if (check.nodeCode === 'PUBLISH') return '发布前'
  if (check.nodeCode === 'PREVIEW') return '教师预览'
  if (check.nodeCode === 'CONFIRM') return '确认入库'
  if (check.nodeCode === 'FILE') return '上传时'
  if (check.itemSeq && check.itemSeq > 0) {
    return `第 ${check.itemSeq} ${props.itemUnit}`
  }
  return '任务汇总'
}

function resultOf(check: AiSecurityCheckItem) {
  return check.summary || check.statusLabel
}

function timeOf(value: string | null) {
  if (!value) return ''
  return value.replace('T', ' ').slice(0, 19)
}
</script>

<template>
  <div class="ai-security-panel" :class="{ 'is-blocked': summary.type === 'danger' }">
    <div class="ai-security-head">
      <span class="ai-security-title">
        <el-icon class="ai-security-icon"><component :is="summary.icon" /></el-icon>
        {{ title }}
      </span>
      <el-tag :type="summary.type" size="small" effect="light">{{ summary.label }}</el-tag>
      <span v-if="securityChecks.length" class="ai-security-counts">
        <template v-if="counts.PASS">通过 {{ counts.PASS }}</template>
        <template v-if="counts.MASKED">· 已脱敏 {{ counts.MASKED }}</template>
        <template v-if="counts.BLOCKED">· 已拦截 {{ counts.BLOCKED }}</template>
        <template v-if="counts.REVIEW">· 待复核 {{ counts.REVIEW }}</template>
        <template v-if="counts.FAILED">· 失败 {{ counts.FAILED }}</template>
        <template v-if="counts.SKIPPED">· 未执行 {{ counts.SKIPPED }}</template>
      </span>
      <span v-if="flowCount" class="ai-security-flow-count">流程记录 {{ flowCount }}</span>
      <el-button link type="primary" size="small" @click="expanded = !expanded">
        {{ expanded ? '收起处理记录' : `查看处理记录${checks.length ? `（${checks.length}）` : ''}` }}
      </el-button>
    </div>

    <el-collapse-transition>
      <div v-show="expanded" class="ai-security-body">
        <div v-if="!checks.length" class="ai-security-empty">本次任务暂无可展示的检查记录</div>
        <div v-for="(check, index) in checks" :key="`${check.itemSeq}-${check.nodeCode}-${index}`" class="ai-security-row">
          <div class="ai-security-row-line1">
            <span class="ai-security-name">{{ check.displayName || check.nodeName }}</span>
            <el-tag :type="typeOf(check.status)" size="small" effect="plain">
              <el-icon class="ai-security-row-icon"><component :is="iconOf(check.status)" /></el-icon>
              {{ check.statusLabel }}
            </el-tag>
            <span v-if="check.ruleCode" class="ai-security-rule">{{ check.ruleCode }}</span>
          </div>
          <div class="ai-security-row-line2">
            <span class="ai-security-category" :class="categoryClass(check.category)">
              {{ check.categoryLabel }}
            </span>
          </div>
          <div class="ai-security-row-line3">
            <span class="ai-security-scope">{{ scopeOf(check) }}</span>
            <span class="ai-security-sep">·</span>
            <span class="ai-security-result">{{ resultOf(check) }}</span>
          </div>
          <div class="ai-security-meta">
            <span v-if="check.eventId">事件编号 #{{ check.eventId }}</span>
            <span v-if="check.updatedAt">{{ timeOf(check.updatedAt) }}</span>
          </div>
        </div>
      </div>
    </el-collapse-transition>
  </div>
</template>

<style scoped>
.ai-security-panel {
  border: 1px solid var(--el-border-color-lighter);
  background: var(--el-fill-color-lighter);
  border-radius: 6px;
  padding: 8px 12px;
  margin: 8px 0;
}

.ai-security-panel.is-blocked {
  border-color: var(--el-color-danger-light-5);
  background: var(--el-color-danger-light-9);
}

.ai-security-head {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.ai-security-title {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 13px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}

.ai-security-icon {
  color: var(--el-color-primary);
}

.ai-security-counts {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.ai-security-flow-count {
  font-size: 12px;
  color: var(--el-text-color-placeholder);
}

.ai-security-body {
  margin-top: 8px;
  border-top: 1px dashed var(--el-border-color-lighter);
  padding-top: 8px;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.ai-security-empty {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.ai-security-row {
  font-size: 12px;
  line-height: 1.6;
  padding-bottom: 8px;
  border-bottom: 1px dashed var(--el-border-color-lighter);
}

.ai-security-row:last-child {
  padding-bottom: 0;
  border-bottom: none;
}

.ai-security-row-line1 {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.ai-security-name {
  font-size: 13px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}

.ai-security-row-icon {
  margin-right: 2px;
}

.ai-security-rule {
  color: var(--el-text-color-placeholder);
  font-family: Consolas, monospace;
  font-size: 11px;
}

.ai-security-row-line2 {
  margin-top: 1px;
}

.ai-security-category {
  display: inline-block;
  font-size: 11px;
  line-height: 18px;
  padding: 0 6px;
  border-radius: 3px;
  font-weight: 600;
}

.cat-data {
  color: #2563eb;
  background: #eff6ff;
}

.cat-model {
  color: #7c3aed;
  background: #f5f3ff;
}

.cat-app {
  color: #ea580c;
  background: #fff7ed;
}

.cat-flow {
  color: #6b7280;
  background: #f3f4f6;
}

.cat-unknown {
  color: #909399;
  background: #f4f4f5;
}

.ai-security-row-line3 {
  margin-top: 3px;
  color: var(--el-text-color-regular);
  display: flex;
  gap: 6px;
  flex-wrap: wrap;
}

.ai-security-scope {
  color: var(--el-text-color-secondary);
  flex: 0 0 auto;
}

.ai-security-sep {
  color: var(--el-text-color-placeholder);
}

.ai-security-result {
  flex: 1 1 auto;
  min-width: 0;
}

.ai-security-meta {
  display: flex;
  gap: 12px;
  color: var(--el-text-color-placeholder);
  margin-top: 2px;
  font-size: 11px;
}
</style>
