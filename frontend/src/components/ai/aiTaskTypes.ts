/** AI 任务进度面板的展示模型（纯展示类型，不承载业务状态） */
export type AiTaskStatusType = 'primary' | 'success' | 'warning' | 'danger' | 'info'

export interface AiTaskItemView {
  key: string | number
  seq: number | string
  typeLabel?: string
  statusText: string
  statusType: AiTaskStatusType
  /** 处理中的状态显示转圈图标 */
  busy?: boolean
  /** 结果摘要（如生成的题干），纯展示 */
  preview?: string
  retryable?: boolean
}

export interface AiTaskCardView {
  key: string | number
  title: string
  subtitle?: string
  statusText: string
  statusType: AiTaskStatusType
  busy?: boolean
  progressText?: string
  items: AiTaskItemView[]
}
