export type Role = 'STUDENT' | 'TEACHER' | 'ADMIN'

export interface ApiResponse<T> {
  code: number
  message: string
  data: T
  requestId: string
  /** 稳定业务原因码（安全类错误使用，如 AI_INPUT_BLOCKED） */
  reasonCode?: string | null
  /** 关联安全事件编号（弹窗去重与处理记录定位） */
  eventId?: number | null
  timestamp: string
}

export interface PageResult<T> {
  list: T[]
  total: number
  page: number
  size: number
}

export interface PageQuery {
  page?: number
  size?: number
}

export type Query = Record<string, string | number | boolean | undefined | null>

export interface LoginResult {
  token: string
  expiresIn: number
  user: {
    id: number
    account: string
    realName: string
    role: Role
  }
}

export interface MeInfo {
  id: number
  account: string
  realName: string
  role: Role
  classIds: number[]
}

export interface UserItem {
  id: number
  account: string
  realName: string
  role: Role
  status: number
  lastLoginAt: string | null
  createdAt: string | null
}

export interface UserDetail extends UserItem {
  classIds: number[]
}

export interface UserCreateForm {
  account: string
  realName: string
  role: Role
  initialPassword: string
  classIds: number[]
}

export interface UserUpdateForm {
  realName?: string
  role?: Role
  status?: number
  classIds?: number[]
}

export interface ClassItem {
  id: number
  name: string
  grade: string
  schoolYear: string | null
  headTeacherId: number | null
  headTeacherName: string | null
  status: number
  studentCount: number
}

export interface MyClass {
  id: number
  name: string
  grade: string
}

export interface ClassForm {
  name: string
  grade: string
  schoolYear?: string
  headTeacherId?: number | null
}

export interface ClassMember {
  userId: number
  account: string
  realName: string
  memberRole: string
  joinedAt: string | null
}

export interface KnowledgeNode {
  id: number
  name: string
  level: number
  sortNo: number | null
  textbookVersion: string | null
  children: KnowledgeNode[]
}

export interface KnowledgeDetail {
  id: number
  parentId: number | null
  parentName: string | null
  subject: string
  name: string
  level: number
  textbookVersion: string | null
  coreContent: string | null
  sortNo: number | null
  status: number
  prerequisites: { id: number; name: string; level: number }[]
}

export interface KnowledgeForm {
  parentId?: number | null
  subject: string
  name: string
  level: number
  textbookVersion?: string
  coreContent?: string
  sortNo?: number
}

export interface OptionItem {
  key: string
  content: string
}

export interface QuestionItem {
  id: number
  subject: string
  questionType: string
  stem: string
  difficulty: number
  reviewStatus: string
  sourceType: string
  createdAt: string
  visibility: string
}

export interface QuestionDetail {
  id: number
  subject: string
  questionType: string
  stem: string
  options: OptionItem[] | null
  answer: string
  difficulty: number
  sourceType: string
  sourceQuestionId: number | null
  reviewStatus: string
  status: number
  aiWarningsJson: string | null
  knowledgeIds: number[]
  visibility: string
}

export interface QuestionForm {
  subject: string
  questionType: string
  stem: string
  options: OptionItem[]
  answer: string
  difficulty: number
  knowledgeIds: number[]
  visibility: string
}

export interface VariantResult {
  variantIds: number[]
  warnings: string[]
}

// ====== V2.11 M4：可视化 AI 出题 ======

/** AI 出题草稿（预览编辑用，可变结构） */
export interface AiQuestionDraft {
  subject: string
  questionType: string
  stem: string
  options: OptionItem[]
  answer: string
  difficulty: number
  checked?: boolean
}

export interface AiGeneratePreviewPayload {
  sourceQuestionId?: number
  source?: {
    subject: string
    questionType: string
    stem: string
    options: OptionItem[] | null
    answer: string
  }
  count: number
  knowledgeIds?: number[]
  difficultyRange?: { min: number; max: number }
  modelId?: number
}

export interface AiGeneratePreviewResult {
  drafts: AiQuestionDraft[]
  warnings: string[]
  demoMode: boolean
  securityChecks: AiSecurityCheckItem[]
}

/** AI 业务安全检查节点（真实后端结果）：PENDING/PASS/MASKED/BLOCKED/REVIEW/FAILED/SKIPPED */
export interface AiSecurityCheckItem {
  id: number | null
  scene: string | null
  itemSeq: number
  nodeCode: string
  nodeName: string
  /** 后端按稳定节点/规则映射的专业检查名称 */
  displayName: string
  /** DATA / MODEL / APP / FLOW / UNKNOWN */
  category: string
  /** 数据安全 / 模型安全 / 应用安全 / 流程记录 / 待归类 */
  categoryLabel: string
  /** 模型调用等流程记录，不参与安全检查通过数统计 */
  flowRecord: boolean
  status: string
  statusLabel: string
  ruleCode: string | null
  summary: string | null
  eventId: number | null
  updatedAt: string | null
}

/** AI 出题异步任务：逐题真实状态（PENDING/RUNNING/DONE/FAILED） */
export interface AiGenerateTaskItemView {
  itemId: number
  seq: number
  status: string
  subject: string | null
  questionType: string | null
  stem: string | null
  options: OptionItem[] | null
  answer: string | null
  difficulty: number | null
  errorMessage: string | null
  elapsedMs: number | null
  errorCode: string | null
  securityEventId: number | null
}

export interface AiGenerateTaskView {
  taskId: number
  sourceQuestionId: number | null
  modelId: number | null
  modelName: string | null
  status: string
  totalItems: number
  doneItems: number
  demoMode: boolean
  warnings: string[]
  errorMsg: string | null
  createdAt: string
  updatedAt: string
  items: AiGenerateTaskItemView[]
  securityChecks: AiSecurityCheckItem[]
}

// ====== 安全中心（独立页面已移除，安全事件仍由后端记录并受审计权限控制） ======

export interface AiGenerateSavePayload {
  items: {
    subject: string
    questionType: string
    stem: string
    options: OptionItem[]
    answer: string
    difficulty: number
    knowledgeIds?: number[]
  }[]
  sourceQuestionId?: number
}

export interface ImportTask {
  id: number
  status: string
  fileName: string
  questionCount: number
  errorMsg: string | null
  createdAt: string
  finishedAt: string | null
  securityChecks: AiSecurityCheckItem[]
}

export interface ImportItem {
  itemNo: number
  questionType: string
  stem: string
  options: OptionItem[] | null
  answer: string
  difficulty: number
  rawText: string | null
  blocked: boolean
  warnings: string[]
  knowledgeIds: number[]
}

export interface ImportItemForm {
  stem: string
  options: OptionItem[]
  answer: string
  questionType: string
  difficulty: number
  knowledgeIds: number[]
}

export interface PaperItem {
  id: number
  name: string
  subject: string
  totalScore: number
  status: string
  questionCount: number
  createdBy: number
  createdAt: string
}

export interface PaperQuestion {
  questionId: number
  seq: number
  score: number
  questionType: string
  stem: string
  difficulty: number
  reviewStatus: string
}

export interface PaperDetail {
  id: number
  name: string
  subject: string
  totalScore: number
  status: string
  createdBy: number
  createdAt: string
  updatedAt: string
  items: PaperQuestion[]
}

export interface PaperForm {
  name: string
  subject: string
  status?: string
}

export interface PaperPreview {
  id: number
  name: string
  subject: string
  status: string
  storedTotalScore: number
  computedTotalScore: number
  questionCount: number
  valid: boolean
  warnings: string[]
  items: PaperQuestion[]
}

export interface AssignmentItem {
  id: number
  classId: number
  className: string
  paperId: number | null
  title: string
  teacherId: number
  startAt: string | null
  dueAt: string | null
  status: string
  allowLate: number
  questionCount: number
  submissionCount: number
  createdAt: string
}

export interface AssignmentQuestion {
  questionId: number
  seq: number
  score: number
  questionType: string
  stem: string
  options: OptionItem[] | null
  difficulty: number
  answer: string | null
}

export interface SubmissionBrief {
  submissionId: number
  attemptNo: number
  status: string
  totalScore: number | null
}

export interface AssignmentDetail {
  id: number
  classId: number
  className: string
  paperId: number | null
  title: string
  description: string | null
  teacherId: number
  startAt: string | null
  dueAt: string | null
  status: string
  allowLate: number
  /** V2.11 主观题批改方式：MANUAL / ON_DEMAND / AUTO */
  subjectiveGradeMode?: string
  createdAt: string
  updatedAt: string
  items: AssignmentQuestion[]
  submission: SubmissionBrief | null
}

export interface AssignmentForm {
  classId: number | null
  paperId?: number | null
  title: string
  description?: string
  startAt?: string
  dueAt?: string
  allowLate?: boolean
  /** V2.11 主观题批改方式：MANUAL / ON_DEMAND / AUTO（新建默认 ON_DEMAND） */
  subjectiveGradeMode?: string
}

export interface AnswerItem {
  answerId: number
  questionId: number
  seq: number
  questionType: string
  stem: string
  options: OptionItem[] | null
  answer: string | null
  studentAnswer: string | null
  score: number | null
  maxScore: number
  gradeStatus: string
  aiAnalysis: string | null
  confidence: number | null
  /** 教师人工调整分（V2.11 M4，仅教师视角返回，学生侧恒 null） */
  reviewedScore: number | null
  reviewedComment: string | null
  errorTags: { id: number; code: string; name: string }[]
}

export interface SubmissionDetail {
  id: number
  assignmentId: number
  assignmentTitle: string
  studentId: number
  attemptNo: number
  status: string
  totalScore: number | null
  maxScore: number
  submittedAt: string | null
  gradedAt: string | null
  items: AnswerItem[]
}

export interface SubmissionItem {
  id: number
  studentId: number
  studentName: string
  attemptNo: number
  status: string
  totalScore: number | null
  submittedAt: string | null
  gradedAt: string | null
  createdAt: string
}

export interface WrongQuestion {
  answerId: number
  questionId: number
  subject: string
  questionType: string
  stem: string
  options: OptionItem[] | null
  lastAnswer: string | null
  score: number | null
  maxScore: number
  answeredAt: string | null
}

export interface ChatSession {
  id: number
  title: string | null
  relatedQuestionId: number | null
  status: string
  lastMessageAt: string | null
  createdAt: string
}

export interface ChatMessage {
  id: number
  role: string
  content: string
  blocked: boolean | null
  filterReason: string | null
  requestId: string | null
  createdAt: string
}

export interface ChatReply {
  messageId: number
  reply: string
  blocked: boolean
  requestId: string
  securityChecks: AiSecurityCheckItem[]
}

export interface KnowledgeStat {
  knowledgeId: number
  name: string
  totalCount: number
  wrongCount: number
  errorRate: number
}

export interface WeakPoint {
  knowledgeId: number
  name: string
  errorRate: number
}

export interface StudentReport {
  studentId: number
  studentName: string
  subject: string | null
  totalAnswers: number
  wrongAnswers: number
  errorRate: number
  knowledgeStats: KnowledgeStat[]
  errorTagDistribution: { code: string; name: string; count: number }[]
  weakPoints: WeakPoint[]
  prerequisiteGaps: WeakPoint[]
  advice: string | null
  recommendedQuestionIds: number[]
}

export interface ClassReport {
  classId: number
  className: string
  subject: string | null
  studentCount: number
  totalAnswers: number
  wrongAnswers: number
  errorRate: number
  knowledgeStats: KnowledgeStat[]
  weakPoints: WeakPoint[]
  hotWrongQuestions: { questionId: number; stem: string; wrongCount: number; totalCount: number; errorRate: number }[]
}

// ====== V2.11 M5：AI 知识图解 ======

export interface KnowledgeGraphStatus {
  /** 内容规划模型（文本类）是否可用 */
  contentPlannerConfigured: boolean
  contentPlannerOptions: { id: number; name: string; modelId: string; scene: string }[]
  /** 图像生成模型（IMAGE 场景）是否已配置 */
  imageModelConfigured: boolean
  imageModelOptions: { id: number; name: string; modelId: string; scene: string }[]
  /** 图片生成流程是否就绪（IMAGE 场景模型已配置即视为就绪） */
  imageGenerationReady: boolean
  blockedReason: string | null
}

export interface HotKnowledgeItem {
  knowledgeId: number
  knowledgeName: string
  wrongCount: number
}

export interface KnowledgeGraphPlanView {
  title: string
  overview: string
  planVersion: number
  confirmed: boolean
  pages: { seq: number; title: string; explain: string; imagePrompt: string }[]
}

export interface StudentKnowledgeGraphItem {
  id: number
  title: string
  className: string
  knowledgeNames: string
  imageCount: number
  publishedAt: string
}

export interface StudentKnowledgeGraphDetail {
  id: number
  title: string
  overview: string
  className: string
  knowledgeNames: string
  pdfAvailable: boolean
  pages: { seq: number; title: string; explain: string; imageId: number }[]
}

export interface KnowledgeGraphTaskCreatePayload {
  classId: number
  title: string
  knowledgeIds: number[]
  contentModelId?: number
  imageModelId?: number
}

export interface KnowledgeGraphTaskView {
  id: number
  classId: number
  className: string
  title: string
  knowledgeIdList: number[]
  knowledgeNames: string
  contentModelId: number | null
  contentModelName: string | null
  imageModelId: number | null
  imageModelName: string | null
  contentPlan: string | null
  planVersion: number
  planConfirmedAt: string | null
  plannedImageCount: number
  doneImageCount: number
  status: string
  errorMsg: string | null
  pdfUrl: string | null
  publishStatus: string
  createdAt: string
  updatedAt: string
  images: {
    id: number
    seq: number
    status: string
    imageUrl: string | null
    errorMsg: string | null
    planVersion: number | null
    securityEventId: number | null
  }[]
  securityChecks: AiSecurityCheckItem[]
}

export interface AiAuditLog {
  id: number
  requestId: string
  userId: number | null
  sessionId: number | null
  callType: string
  provider: string
  modelName: string
  promptInput: string | null
  modelOutput: string | null
  status: string
  errorCode: string | null
  durationMs: number | null
  inputMasked: number | null
  ip: string | null
  createdAt: string
}

export interface WebAuditLog {
  id: number
  requestId: string
  userId: number | null
  operationType: string
  module: string
  method: string
  path: string
  targetType: string | null
  targetId: string | null
  statusCode: number | null
  durationMs: number | null
  ip: string | null
  createdAt: string
}

export interface TraceResult {
  webLog: WebAuditLog | null
  aiLogs: AiAuditLog[]
}

// ====== 大模型配置（V2.11 M2） ======

export type LlmScene = 'CHAT' | 'GRADE' | 'VARIANT' | 'SCRIPT' | 'VIDEO' | 'GENERAL'

export interface LlmModelItem {
  id: number
  name: string
  provider: string
  baseUrl: string
  apiKeyMasked: string | null
  modelId: string
  scene: string
  enabled: number
  isDefault: number
  remark: string | null
  createdAt: string
  updatedAt: string
}

export interface LlmModelForm {
  name: string
  provider: string
  baseUrl: string
  apiKey?: string
  modelId: string
  scene: LlmScene | string
  remark?: string
}

export interface LlmModelTestResult {
  success: boolean
  latencyMs: number
  message: string
  modelName: string | null
}

export interface LlmModelOption {
  id: number
  name: string
  modelId: string
  scene: string
}

// ====== V2.11 教师触发的 AI 批改任务 ======

export interface GradeTaskCreatePayload {
  submissionIds: number[]
  questionIds?: number[] | null
  modelId?: number | null
}

export interface GradeTaskItemView {
  itemId: number
  questionId: number
  seq: number
  questionType: string | null
  stemBrief: string | null
  studentAnswer: string | null
  maxScore: number
  currentScore: number | null
  currentGradeStatus: string | null
  teacherAdjusted: boolean
  itemStatus: string
  newScore: number | null
  confidence: number | null
  analysis: string | null
  errorMessage: string | null
  errorCode: string | null
  securityEventId: number | null
}

export interface GradeTaskView {
  id: number
  submissionId: number
  assignmentId: number
  modelId: number | null
  modelName: string | null
  status: string
  totalItems: number
  doneItems: number
  createdAt: string
  updatedAt: string
  submission: {
    submissionId: number
    attemptNo: number | null
    studentName: string | null
    assignmentTitle: string | null
  } | null
  items: GradeTaskItemView[]
  securityChecks: AiSecurityCheckItem[]
}
