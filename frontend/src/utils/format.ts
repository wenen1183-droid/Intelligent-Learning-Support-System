export function formatDateTime(value?: string | null): string {
  if (!value) return '-'
  return value.replace('T', ' ').slice(0, 19)
}

export function formatDate(value?: string | null): string {
  if (!value) return '-'
  return value.slice(0, 10)
}

export function percent(value?: number | null): string {
  if (value === null || value === undefined) return '-'
  return `${(Number(value) * 100).toFixed(1)}%`
}

export const roleLabels: Record<string, string> = {
  STUDENT: '学生',
  TEACHER: '教师',
  ADMIN: '管理员'
}

export function roleLabel(role?: string | null): string {
  return role ? roleLabels[role] || role : '-'
}

export const questionTypeLabels: Record<string, string> = {
  SINGLE_CHOICE: '单选题',
  MULTIPLE_CHOICE: '多选题',
  TRUE_FALSE: '判断题',
  FILL_BLANK: '填空题',
  SHORT_ANSWER: '简答题',
  READING_COMPREHENSION: '阅读理解',
  TRANSLATION: '翻译题'
}

export function questionTypeLabel(type?: string | null): string {
  return type ? questionTypeLabels[type] || type : '-'
}

export const difficultyLabels: Record<number, string> = {
  1: '很容易',
  2: '较容易',
  3: '中等',
  4: '较难',
  5: '很难'
}

export function difficultyLabel(value?: number | null): string {
  return value ? difficultyLabels[value] || String(value) : '-'
}

export const assignmentStatusLabels: Record<string, string> = {
  DRAFT: '草稿',
  PUBLISHED: '已发布',
  CLOSED: '已关闭'
}

export const submissionStatusLabels: Record<string, string> = {
  DRAFT: '作答中',
  SUBMITTED: '已提交',
  GRADING: '批改中',
  GRADED: '已批改'
}
// reviewStatus：题目审核状态（题库 AI 变式题审核）
// V2.11 M3：答题复核（NONE/PENDING）已随教师复核流程删除
export const reviewStatusLabels: Record<string, string> = {
  PENDING_REVIEW: '待审核',
  APPROVED: '已审核',
  REJECTED: '已驳回'
}

// V2.11 M5：AI 知识图解任务状态
export const kgTaskStatusLabels: Record<string, string> = {
  PLANNING: '待规划',
  PLANNED: '方案已确认',
  GENERATING: '图片生成中',
  PARTIAL: '部分完成',
  COMPLETED: '全部完成',
  FAILED: '生成失败'
}

export const kgPublishStatusLabels: Record<string, string> = {
  DRAFT: '未下发',
  PUBLISHED: '已下发'
}

// V2.11 M5 第二步：图解单张图片生成状态
export const kgImageStatusLabels: Record<string, string> = {
  PENDING: '等待生成',
  RUNNING: '生成中',
  DONE: '已完成',
  FAILED: '生成失败'
}

export function labelOf(map: Record<string, string>, value?: string | null): string {
  return value ? map[value] || value : '-'
}
