<script setup lang="ts">
import { computed } from 'vue'
import AppLayout from '@/layouts/AppLayout.vue'
import AiAssistantBall from '@/components/assistant/AiAssistantBall.vue'
import { useAuthStore } from '@/stores/auth'
import { useRoute } from 'vue-router'

const route = useRoute()
const auth = useAuthStore()

// 仅学生端展示 AI 助手（现有 /chat 接口仅对学生开放提问）
const showAssistant = computed(
  () => route.meta.layout !== false && auth.isLoggedIn && auth.role === 'STUDENT'
)
</script>

<template>
  <AppLayout v-if="route.meta.layout !== false" />
  <router-view v-else />
  <AiAssistantBall v-if="showAssistant" />
</template>
