<script setup lang="ts">
import { useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { homePath } from '@/utils/constants'

const router = useRouter()
const auth = useAuthStore()

function goHome() {
  router.push(auth.isLoggedIn ? homePath(auth.role) : '/login')
}
</script>

<template>
  <div class="error-page">
    <h1>403</h1>
    <p>无权限访问该页面</p>
    <el-button type="primary" @click="goHome">返回首页</el-button>
  </div>
</template>

<style scoped>
.error-page {
  height: 100%;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 12px;
  color: #606266;
}

.error-page h1 {
  font-size: 64px;
  margin: 0;
  color: #409eff;
}
</style>
