<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import jellyfish from '@/assets/jellyfish.png'
import AiChatPanel from './AiChatPanel.vue'

/**
 * AI 助手悬浮球：按住可拖动，点击展开聊天窗口，关闭后恢复为水母。
 * 位置按视口比例存 localStorage，刷新后恢复；拖动与点击通过位移阈值区分。
 */

const BALL_SIZE = 64
const SAFE = 12
const STORAGE_KEY = 'smart_study_assistant_position'
const PANEL_W = 384
const PANEL_H = 588
const PANEL_GAP = 14
const DRAG_THRESHOLD = 5

const open = ref(false)
const dragging = ref(false)
const ballRef = ref<HTMLElement | null>(null)
const pos = reactive({ x: SAFE, y: SAFE })
const viewport = reactive({ w: window.innerWidth, h: window.innerHeight })

let startClientX = 0
let startClientY = 0
let originX = 0
let originY = 0
let pointerId: number | null = null
let moved = false
let suppressClick = false // 拖动后抑制紧随的 click，避免误展开

function clamp(value: number, min: number, max: number) {
  return Math.min(Math.max(value, min), Math.max(min, max))
}

function maxX() {
  return Math.max(SAFE, viewport.w - BALL_SIZE - SAFE)
}

function maxY() {
  return Math.max(SAFE, viewport.h - BALL_SIZE - SAFE)
}

/** 读取上次位置（按比例恢复，兼容窗口尺寸变化） */
function restorePosition() {
  pos.x = maxX()
  pos.y = maxY()
  const raw = localStorage.getItem(STORAGE_KEY)
  if (!raw) return
  try {
    const saved = JSON.parse(raw) as { rx?: number; ry?: number }
    if (typeof saved.rx === 'number' && typeof saved.ry === 'number') {
      pos.x = SAFE + clamp(saved.rx, 0, 1) * (maxX() - SAFE)
      pos.y = SAFE + clamp(saved.ry, 0, 1) * (maxY() - SAFE)
    }
  } catch {
    // 本地存储损坏时回退到默认位置，不影响使用
  }
}

function savePosition() {
  const spanX = maxX() - SAFE
  const spanY = maxY() - SAFE
  const rx = spanX > 0 ? (pos.x - SAFE) / spanX : 0
  const ry = spanY > 0 ? (pos.y - SAFE) / spanY : 0
  localStorage.setItem(STORAGE_KEY, JSON.stringify({ rx, ry }))
}

function onPointerDown(event: PointerEvent) {
  if (event.button !== 0 && event.pointerType === 'mouse') return
  pointerId = event.pointerId
  moved = false
  suppressClick = false
  dragging.value = false
  startClientX = event.clientX
  startClientY = event.clientY
  originX = pos.x
  originY = pos.y
  try {
    ballRef.value?.setPointerCapture?.(event.pointerId)
  } catch {
    // 部分环境不支持指针捕获，退化为元素内事件，不影响拖动判定
  }
  event.preventDefault()
}

function onPointerMove(event: PointerEvent) {
  if (pointerId === null || event.pointerId !== pointerId) return
  const dx = event.clientX - startClientX
  const dy = event.clientY - startClientY
  if (!moved && Math.hypot(dx, dy) > DRAG_THRESHOLD) {
    moved = true
    dragging.value = true
  }
  if (!moved) return
  pos.x = clamp(originX + dx, SAFE, maxX())
  pos.y = clamp(originY + dy, SAFE, maxY())
}

function onPointerUp(event: PointerEvent) {
  if (pointerId === null || event.pointerId !== pointerId) return
  try {
    ballRef.value?.releasePointerCapture?.(event.pointerId)
  } catch {
    // 指针已被释放时忽略，不影响点击判定
  }
  pointerId = null
  if (moved) {
    dragging.value = false
    suppressClick = true
    savePosition()
    return
  }
  // 未发生位移视为点击，展开聊天窗口
  open.value = true
}

/** click 兜底：pointer 事件不可用（或被合成点击触发）时也能展开；拖动后的 click 被抑制 */
function onBallClick() {
  if (suppressClick) {
    suppressClick = false
    return
  }
  if (pointerId !== null) return // pointer 流程已处理（pointerup 已展开，此时球已卸载，通常不会再进入）
  open.value = true
}

function onPointerCancel(event: PointerEvent) {
  if (pointerId === null || event.pointerId !== pointerId) return
  pointerId = null
  dragging.value = false
  pos.x = clamp(pos.x, SAFE, maxX())
  pos.y = clamp(pos.y, SAFE, maxY())
  savePosition()
}

function onResize() {
  viewport.w = window.innerWidth
  viewport.h = window.innerHeight
  pos.x = clamp(pos.x, SAFE, maxX())
  pos.y = clamp(pos.y, SAFE, maxY())
  savePosition()
}

const isMobile = computed(() => viewport.w < 640)

/** 聊天窗口定位：优先出现在悬浮球左侧，空间不足则放右侧 */
const panelStyle = computed<Record<string, string>>(() => {
  if (isMobile.value) {
    return { left: '10px', right: '10px', top: '10px', bottom: '10px', width: 'auto', height: 'auto' }
  }
  const height = Math.min(PANEL_H, viewport.h - SAFE * 2)
  let left = pos.x - PANEL_W - PANEL_GAP
  if (left < SAFE) {
    left = pos.x + BALL_SIZE + PANEL_GAP
  }
  left = clamp(left, SAFE, viewport.w - PANEL_W - SAFE)
  const top = clamp(pos.y - 180, SAFE, viewport.h - height - SAFE)
  return {
    left: `${left}px`,
    top: `${top}px`,
    width: `${PANEL_W}px`,
    height: `${height}px`,
    right: 'auto',
    bottom: 'auto'
  }
})

onMounted(() => {
  restorePosition()
  window.addEventListener('resize', onResize)
})

onBeforeUnmount(() => {
  window.removeEventListener('resize', onResize)
})
</script>

<template>
  <AiChatPanel
    v-if="open"
    class="assistant-panel-fixed"
    :style="panelStyle"
    @close="open = false"
  />

  <button
    v-else
    ref="ballRef"
    type="button"
    class="assistant-ball"
    :class="{ dragging }"
    :style="{ left: `${pos.x}px`, top: `${pos.y}px` }"
    aria-label="打开 AI 学习助手"
    @pointerdown="onPointerDown"
    @pointermove="onPointerMove"
    @pointerup="onPointerUp"
    @pointercancel="onPointerCancel"
    @click="onBallClick"
    @contextmenu.prevent
    @keydown.enter.prevent="open = true"
    @keydown.space.prevent="open = true"
  >
    <span class="ball-halo" aria-hidden="true" />
    <img :src="jellyfish" alt="AI 学习助手" class="ball-image" draggable="false" />
    <span class="ball-hint">点我提问</span>
  </button>
</template>

<style scoped>
.assistant-panel-fixed {
  position: fixed;
  z-index: 2600;
}

.assistant-ball {
  position: fixed;
  z-index: 2600;
  width: 64px;
  height: 64px;
  padding: 0;
  border: none;
  border-radius: 50%;
  background: #e2cdf4;
  cursor: grab;
  touch-action: none;
  user-select: none;
  -webkit-user-select: none;
  box-shadow: 0 6px 18px rgba(72, 118, 200, 0.28);
  transition: box-shadow 0.2s ease, transform 0.2s ease;
}

.assistant-ball.dragging {
  cursor: grabbing;
  transition: none;
  box-shadow: 0 12px 28px rgba(72, 118, 200, 0.36);
}

.ball-image {
  position: relative;
  display: block;
  width: 100%;
  height: 100%;
  border-radius: 50%;
  object-fit: cover;
  -webkit-user-drag: none;
  animation: jelly-float 3.2s ease-in-out infinite;
}

.assistant-ball.dragging .ball-image {
  animation-play-state: paused;
}

.ball-halo {
  position: absolute;
  inset: -6px;
  border-radius: 50%;
  background: radial-gradient(circle, rgba(120, 180, 255, 0.35) 0%, rgba(120, 180, 255, 0) 70%);
  animation: halo-pulse 3.2s ease-in-out infinite;
  pointer-events: none;
}

.assistant-ball.dragging .ball-halo {
  animation-play-state: paused;
}

.ball-hint {
  position: absolute;
  right: calc(100% + 10px);
  top: 50%;
  transform: translateY(-50%) translateX(6px);
  padding: 4px 10px;
  border-radius: 12px;
  background: rgba(31, 45, 61, 0.86);
  color: #fff;
  font-size: 12px;
  white-space: nowrap;
  opacity: 0;
  pointer-events: none;
  transition: opacity 0.2s ease, transform 0.2s ease;
}

.assistant-ball:hover .ball-hint {
  opacity: 1;
  transform: translateY(-50%) translateX(0);
}

.assistant-ball.dragging .ball-hint {
  opacity: 0;
}

@keyframes jelly-float {
  0%,
  100% {
    transform: translateY(0);
  }
  50% {
    transform: translateY(-6px);
  }
}

@keyframes halo-pulse {
  0%,
  100% {
    opacity: 0.55;
    transform: scale(1);
  }
  50% {
    opacity: 0.95;
    transform: scale(1.06);
  }
}

@media (prefers-reduced-motion: reduce) {
  .ball-image,
  .ball-halo {
    animation: none;
  }
}
</style>
