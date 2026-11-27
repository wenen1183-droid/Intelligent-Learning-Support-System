<script setup lang="ts">
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessageBox } from 'element-plus'
import { useAuthStore } from '@/stores/auth'
import { homePath } from '@/utils/constants'
import { roleLabel } from '@/utils/format'

interface MenuItem {
  path: string
  title: string
}

const auth = useAuthStore()
const route = useRoute()
const router = useRouter()

const menus = computed<MenuItem[]>(() => {
  if (auth.role === 'STUDENT') {
    return [
      { path: '/student/home', title: '工作台' },
      { path: '/student/assignments', title: '我的作业' },
      { path: '/student/wrong-questions', title: '错题本' },
      { path: '/student/chat', title: '智能答疑' },
      { path: '/student/microcourses', title: 'AI 知识图解' },
      { path: '/student/report', title: '学情报告' }
    ]
  }
  if (auth.role === 'TEACHER') {
    return [
      { path: '/teacher/questions', title: '题库管理' },
      { path: '/teacher/questions/import', title: 'docx 题库导入' },
      { path: '/teacher/papers', title: '试卷组装' },
      { path: '/teacher/assignments', title: '作业布置' },
      { path: '/teacher/analytics', title: '班级学情' },
      { path: '/teacher/microcourses', title: 'AI 知识图解' }
    ]
  }
  return [
    { path: '/admin/users', title: '账号管理' },
    { path: '/admin/classes', title: '班级管理' },
    { path: '/admin/knowledge', title: '知识点管理' },
    { path: '/admin/audit', title: 'AI 审计查询' },
    { path: '/admin/config', title: '大模型配置' }
  ]
})

const activePath = computed(() => {
  const current = route.path
  const matched = menus.value
    .filter((item) => current.startsWith(item.path))
    .sort((a, b) => b.path.length - a.path.length)[0]
  return matched?.path || current
})

const currentTitle = computed(() => (route.meta.title as string) || '智能助学系统')

async function handleCommand(command: string) {
  if (command === 'password') {
    router.push('/password')
    return
  }
  if (command === 'logout') {
    await ElMessageBox.confirm('确认退出登录？', '提示', { type: 'warning' })
    await auth.logout()
    router.push('/login')
  }
}

function goHome() {
  router.push(homePath(auth.role))
}
</script>

<template>
  <el-container class="layout">
    <el-aside width="220px" class="aside">
      <div class="logo" @click="goHome">智能助学系统</div>
      <el-menu :default-active="activePath" router class="menu">
        <el-menu-item v-for="item in menus" :key="item.path" :index="item.path">
          {{ item.title }}
        </el-menu-item>
      </el-menu>
    </el-aside>
    <el-container>
      <el-header class="header">
        <div class="header-title">{{ currentTitle }}</div>
        <div class="header-user">
          <span class="role-tag">{{ roleLabel(auth.role) }}</span>
          <el-dropdown trigger="click" @command="handleCommand">
            <span class="user-name">{{ auth.user?.realName || auth.user?.account }}</span>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="password">修改密码</el-dropdown-item>
                <el-dropdown-item command="logout">退出登录</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </el-header>
      <el-main class="main">
        <router-view />
      </el-main>
    </el-container>
  </el-container>
</template>

<style scoped>
.layout {
  height: 100%;
}

.aside {
  background: #1f2d3d;
  overflow-x: hidden;
}

.logo {
  height: 60px;
  line-height: 60px;
  text-align: center;
  color: #fff;
  font-size: 17px;
  font-weight: 600;
  letter-spacing: 1px;
  cursor: pointer;
}

.menu {
  border-right: none;
  background: transparent;
}

.menu :deep(.el-menu-item) {
  color: #c0c4cc;
}

.menu :deep(.el-menu-item:hover) {
  background: #2b3b4e;
  color: #fff;
}

.menu :deep(.el-menu-item.is-active) {
  background: #409eff;
  color: #fff;
}

.header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  background: #fff;
  border-bottom: 1px solid #ebeef5;
  height: 60px;
}

.header-title {
  font-size: 16px;
  font-weight: 600;
}

.header-user {
  display: flex;
  align-items: center;
  gap: 12px;
}

.role-tag {
  background: #ecf5ff;
  color: #409eff;
  border-radius: 4px;
  padding: 2px 8px;
  font-size: 12px;
}

.user-name {
  cursor: pointer;
  color: #303133;
}

.main {
  padding: 0;
  overflow-y: auto;
}
</style>
