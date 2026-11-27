// V2.11 M5：AI 知识图解（教师端 + 学生端接口）
// 第二步：高频错题、内容方案生成/确认、图片生成/重试、PDF、下发、学生查看、资源代理下载
import { http } from './request'
import type { AxiosResponse } from 'axios'
import type {
  HotKnowledgeItem,
  KnowledgeGraphPlanView,
  KnowledgeGraphStatus,
  KnowledgeGraphTaskCreatePayload,
  KnowledgeGraphTaskView,
  PageResult,
  StudentKnowledgeGraphDetail,
  StudentKnowledgeGraphItem
} from '@/types/api'

/** 模块配置状态（内容规划/图像生成模型能力区分） */
export function knowledgeGraphStatus(): Promise<KnowledgeGraphStatus> {
  return http.get<KnowledgeGraphStatus>('/teacher/knowledge-graphs/status')
}

/** 班级高频错题知识点统计（教师选择知识点的数据来源） */
export function hotKnowledge(classId: number, limit = 10): Promise<HotKnowledgeItem[]> {
  return http.get<HotKnowledgeItem[]>('/teacher/knowledge-graphs/hot-knowledge', { classId, limit })
}

/** 创建图解任务（仅写入教师真实选择，状态 PLANNING） */
export function createKnowledgeGraphTask(payload: KnowledgeGraphTaskCreatePayload): Promise<number> {
  return http.post<number>('/teacher/knowledge-graphs', payload)
}

/** 任务列表（教师本人创建） */
export function pageKnowledgeGraphTasks(page: number, size: number): Promise<PageResult<KnowledgeGraphTaskView>> {
  return http.get<PageResult<KnowledgeGraphTaskView>>('/teacher/knowledge-graphs/tasks', { page, size })
}

/** 任务详情（含内容方案与逐张图片结果） */
export function getKnowledgeGraphTask(id: number): Promise<KnowledgeGraphTaskView> {
  return http.get<KnowledgeGraphTaskView>(`/teacher/knowledge-graphs/tasks/${id}`)
}

/** 生成内容方案（真实调用内容规划模型，耗时约 1-2 分钟） */
export function generateKgPlan(
  taskId: number,
  payload: { modelId?: number; imageCount?: number }
): Promise<KnowledgeGraphPlanView> {
  // 内容方案真实调用内容模型（约 1-2 分钟），放宽前端超时避免误判网络异常
  return http.post<KnowledgeGraphPlanView>(`/teacher/knowledge-graphs/tasks/${taskId}/plan`, payload, { timeout: 300000 })
}

/** 确认内容方案（锁定图片数量，确认后才能启动图片生成） */
export function confirmKgPlan(taskId: number): Promise<void> {
  return http.post<void>(`/teacher/knowledge-graphs/tasks/${taskId}/plan/confirm`)
}

/** 启动图片生成（异步逐张真实生成，前端需轮询任务详情） */
export function startKgGeneration(taskId: number): Promise<void> {
  return http.post<void>(`/teacher/knowledge-graphs/tasks/${taskId}/generate`)
}

/** 单张失败图片重试 */
export function retryKgImage(taskId: number, imageId: number): Promise<void> {
  return http.post<void>(`/teacher/knowledge-graphs/tasks/${taskId}/images/${imageId}/retry`)
}

/** 图片全部完成后重试 PDF 合成 */
export function retryKgPdf(taskId: number): Promise<void> {
  return http.post<void>(`/teacher/knowledge-graphs/tasks/${taskId}/pdf/retry`)
}

/** 下发（学生可见） */
export function publishKgTask(taskId: number): Promise<void> {
  return http.post<void>(`/teacher/knowledge-graphs/tasks/${taskId}/publish`)
}

/** 删除图解任务（含图片与 PDF；生成中不可删；已下发任务删除后学生端同步不可见） */
export function deleteKgTask(taskId: number): Promise<void> {
  return http.delete<void>(`/teacher/knowledge-graphs/tasks/${taskId}`)
}

/** 教师下载任务图片（代理本地存储文件，需附带登录态） */
export function downloadKgImage(imageId: number): Promise<AxiosResponse<Blob>> {
  return http.download(`/teacher/knowledge-graphs/images/${imageId}/file`)
}

/** 教师下载任务 PDF */
export function downloadKgPdf(taskId: number): Promise<AxiosResponse<Blob>> {
  return http.download(`/teacher/knowledge-graphs/tasks/${taskId}/pdf`)
}

// ====== 学生端 ======

/** 已下发图解列表（本班） */
export function studentKgPage(page: number, size: number): Promise<PageResult<StudentKnowledgeGraphItem>> {
  return http.get<PageResult<StudentKnowledgeGraphItem>>('/student/knowledge-graphs', { page, size })
}

/** 图解详情（逐页图片 + 讲解） */
export function studentKgView(id: number): Promise<StudentKnowledgeGraphDetail> {
  return http.get<StudentKnowledgeGraphDetail>(`/student/knowledge-graphs/${id}`)
}

/** 学生查看图片文件（代理本地存储文件） */
export function downloadStudentKgImage(imageId: number): Promise<AxiosResponse<Blob>> {
  return http.download(`/student/knowledge-graphs/images/${imageId}/file`)
}

/** 学生下载 PDF */
export function downloadStudentKgPdf(id: number): Promise<AxiosResponse<Blob>> {
  return http.download(`/student/knowledge-graphs/${id}/pdf`)
}
