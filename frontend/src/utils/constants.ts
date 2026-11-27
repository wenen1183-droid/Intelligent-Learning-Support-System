import type { Role } from '@/types/api'

export function homePath(role: string): string {
  if (role === 'TEACHER') return '/teacher/questions'
  if (role === 'ADMIN') return '/admin/users'
  return '/student/home'
}

export function defaultSize(): number {
  return 10
}

export const subjects: string[] = ['语文', '数学', '英语', '物理', '化学', '生物', '历史', '地理', '政治']

export const knowledgeRootId = 1

export const roleOptions: { label: string; value: Role }[] = [
  { label: '学生', value: 'STUDENT' },
  { label: '教师', value: 'TEACHER' },
  { label: '管理员', value: 'ADMIN' }
]

export const questionTypeOptions = [
  { label: '单选题', value: 'SINGLE_CHOICE' },
  { label: '多选题', value: 'MULTIPLE_CHOICE' },
  { label: '判断题', value: 'TRUE_FALSE' },
  { label: '填空题', value: 'FILL_BLANK' },
  { label: '简答题', value: 'SHORT_ANSWER' },
  { label: '阅读理解', value: 'READING_COMPREHENSION' },
  { label: '翻译题', value: 'TRANSLATION' }
]

export const difficultyOptions = [
  { label: '1 很容易', value: 1 },
  { label: '2 较容易', value: 2 },
  { label: '3 中等', value: 3 },
  { label: '4 较难', value: 4 },
  { label: '5 很难', value: 5 }
]

export const visibilityOptions = [
  { label: '公开（全校可见）', value: 'PUBLIC' },
  { label: '私有（仅本人可见）', value: 'PRIVATE' }
]

export const paperStatusOptions = [
  { label: '草稿', value: 'DRAFT' },
  { label: '已发布', value: 'PUBLISHED' },
  { label: '已归档', value: 'ARCHIVED' }
]
