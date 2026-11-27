import { createRouter, createWebHistory, type RouteRecordRaw } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { homePath } from '@/utils/constants'

const routes: RouteRecordRaw[] = [
  {
    path: '/login',
    name: 'login',
    component: () => import('@/views/auth/LoginView.vue'),
    meta: { public: true, layout: false, title: '登录' }
  },
  {
    path: '/403',
    name: 'forbidden',
    component: () => import('@/views/common/ForbiddenView.vue'),
    meta: { layout: false, title: '无权限' }
  },
  {
    path: '/404',
    name: 'not-found',
    component: () => import('@/views/common/NotFoundView.vue'),
    meta: { layout: false, title: '页面不存在' }
  },
  {
    path: '/password',
    name: 'password',
    component: () => import('@/views/common/PasswordView.vue'),
    meta: { title: '修改密码', roles: ['STUDENT', 'TEACHER', 'ADMIN'] }
  },
  {
    path: '/student',
    redirect: '/student/home',
    meta: { roles: ['STUDENT'] },
    children: [
      {
        path: 'home',
        name: 'student-home',
        component: () => import('@/views/student/HomeView.vue'),
        meta: { title: '工作台', roles: ['STUDENT'] }
      },
      {
        path: 'assignments',
        name: 'student-assignments',
        component: () => import('@/views/student/AssignmentsView.vue'),
        meta: { title: '我的作业', roles: ['STUDENT'] }
      },
      {
        path: 'assignments/:id',
        name: 'student-assignment-detail',
        component: () => import('@/views/student/AssignmentDetailView.vue'),
        meta: { title: '作业作答', roles: ['STUDENT'] }
      },
      {
        path: 'wrong-questions',
        name: 'student-wrong-questions',
        component: () => import('@/views/student/WrongQuestionsView.vue'),
        meta: { title: '错题本', roles: ['STUDENT'] }
      },
      {
        path: 'chat',
        name: 'student-chat',
        component: () => import('@/views/student/ChatView.vue'),
        meta: { title: '智能答疑', roles: ['STUDENT'] }
      },
      {
        path: 'microcourses',
        name: 'student-microcourses',
        component: () => import('@/views/student/MicrocoursesView.vue'),
        // V2.11 M5：页面为 AI 知识图解，保留原路径做旧链接兼容
        meta: { title: 'AI 知识图解', roles: ['STUDENT'] }
      },
      {
        path: 'report',
        name: 'student-report',
        component: () => import('@/views/student/ReportView.vue'),
        meta: { title: '学情报告', roles: ['STUDENT'] }
      }
    ]
  },
  {
    path: '/teacher',
    redirect: '/teacher/questions',
    meta: { roles: ['TEACHER'] },
    children: [
      {
        path: 'questions',
        name: 'teacher-questions',
        component: () => import('@/views/teacher/QuestionBankView.vue'),
        meta: { title: '题库管理', roles: ['TEACHER'] }
      },
      {
        path: 'questions/import',
        name: 'teacher-question-import',
        component: () => import('@/views/teacher/QuestionImportView.vue'),
        meta: { title: 'docx 题库导入', roles: ['TEACHER'] }
      },
      {
        path: 'papers',
        name: 'teacher-papers',
        component: () => import('@/views/teacher/PapersView.vue'),
        meta: { title: '试卷组装', roles: ['TEACHER'] }
      },
      {
        path: 'papers/:id',
        name: 'teacher-paper-detail',
        component: () => import('@/views/teacher/PaperDetailView.vue'),
        meta: { title: '组卷编辑', roles: ['TEACHER'] }
      },
      {
        path: 'assignments',
        name: 'teacher-assignments',
        component: () => import('@/views/teacher/AssignmentsView.vue'),
        meta: { title: '作业布置', roles: ['TEACHER'] }
      },
      {
        path: 'analytics',
        name: 'teacher-analytics',
        component: () => import('@/views/teacher/AnalyticsView.vue'),
        meta: { title: '班级学情', roles: ['TEACHER'] }
      },
      {
        path: 'microcourses',
        name: 'teacher-microcourses',
        component: () => import('@/views/teacher/MicrocoursesView.vue'),
        // V2.11 M5：页面为 AI 知识图解，保留原路径做旧链接兼容
        meta: { title: 'AI 知识图解', roles: ['TEACHER'] }
      }
    ]
  },
  {
    path: '/admin',
    redirect: '/admin/users',
    meta: { roles: ['ADMIN'] },
    children: [
      {
        path: 'users',
        name: 'admin-users',
        component: () => import('@/views/admin/UsersView.vue'),
        meta: { title: '账号管理', roles: ['ADMIN'] }
      },
      {
        path: 'classes',
        name: 'admin-classes',
        component: () => import('@/views/admin/ClassesView.vue'),
        meta: { title: '班级管理', roles: ['ADMIN'] }
      },
      {
        path: 'knowledge',
        name: 'admin-knowledge',
        component: () => import('@/views/admin/KnowledgeView.vue'),
        meta: { title: '知识点管理', roles: ['ADMIN'] }
      },
      {
        path: 'audit',
        name: 'admin-audit',
        component: () => import('@/views/admin/AuditView.vue'),
        meta: { title: 'AI 审计查询', roles: ['ADMIN'] }
      },
      {
        path: 'config',
        name: 'admin-config',
        component: () => import('@/views/admin/ConfigView.vue'),
        meta: { title: '大模型配置', roles: ['ADMIN'] }
      }
    ]
  },
  {
    path: '/:pathMatch(.*)*',
    name: 'catch-all',
    redirect: '/404'
  }
]

const router = createRouter({
  history: createWebHistory(),
  routes
})

router.beforeEach(async (to) => {
  const auth = useAuthStore()
  if (!auth.ready) {
    await auth.restore()
  }
  if (to.meta.public) {
    if (auth.isLoggedIn && to.path === '/login') {
      return homePath(auth.role)
    }
    return true
  }
  if (!auth.isLoggedIn) {
    return { path: '/login', query: { redirect: to.fullPath } }
  }
  const roles = to.meta.roles as string[] | undefined
  if (roles && !roles.includes(auth.role)) {
    return '/403'
  }
  return true
})

router.afterEach((to) => {
  const title = to.meta.title as string | undefined
  document.title = title ? `${title} · 智能助学系统` : '智能助学系统'
})

export default router
