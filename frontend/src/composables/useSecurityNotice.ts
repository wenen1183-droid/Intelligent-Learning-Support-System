import { ElMessageBox } from 'element-plus'
import type { AiSecurityCheckItem } from '@/types/api'
import { isSecurityErrorCode, type ApiError } from '@/api/request'

/** 已提示过的事件（同步请求用 eventId，异步轮询用 scene+item+node+status 兜底） */
const notified = new Set<string>()

function keyOf(check: AiSecurityCheckItem): string {
  if (check.eventId) {
    return `evt-${check.eventId}`
  }
  return `${check.scene || ''}-${check.itemSeq}-${check.nodeCode}-${check.status}`
}

export interface SecurityNoticeHandlers {
  /** 查看受影响的任务项（题目序号） */
  onViewItem?: (itemSeq: number) => void
  /** 转人工复核（题目序号） */
  onManualReview?: (itemSeq: number) => void
}

/**
 * 异步任务安全检查提示：同一事件轮询多次只弹一次；批量命中合并为一条提示。
 * 只在页面收到后端真实检查结果后调用，不根据本地计时器推断。
 */
export function notifySecurityChecks(checks: AiSecurityCheckItem[], handlers: SecurityNoticeHandlers = {}) {
  const fresh = (checks || []).filter((check) => {
    if (check.status !== 'BLOCKED' && check.status !== 'REVIEW') {
      return false
    }
    const key = keyOf(check)
    if (notified.has(key)) {
      return false
    }
    notified.add(key)
    return true
  })
  if (!fresh.length) {
    return
  }
  const blocked = fresh.filter((check) => check.status === 'BLOCKED')
  const review = fresh.filter((check) => check.status === 'REVIEW')
  const primary = blocked[0] || review[0]
  const isBlocked = blocked.length > 0
  const lines = fresh.slice(0, 3).map((check) => {
    const prefix = check.itemSeq ? `第 ${check.itemSeq} 题：` : ''
    return `· ${prefix}${check.summary || check.statusLabel}`
  })
  if (fresh.length > 3) {
    lines.push(`· 另有 ${fresh.length - 3} 项，请在「查看处理记录」中查看`)
  }
  const title = isBlocked ? 'AI 指令已拦截' : 'AI 评分结果未采用'
  const tail = isBlocked
    ? '受影响的内容未提交给 AI，原作答和已有成绩已保留。'
    : '异常结果未采用，已有成绩未更新，请人工复核。'
  const message = `${lines.join('\n')}\n${tail}`
  const canAct = primary.itemSeq > 0 && (isBlocked ? handlers.onViewItem : handlers.onManualReview)
  if (canAct) {
    ElMessageBox.confirm(message, title, {
      confirmButtonText: isBlocked ? '查看该题' : '转人工复核',
      cancelButtonText: '关闭',
      type: isBlocked ? 'warning' : 'error',
      customClass: 'security-notice-box'
    })
      .then(() => {
        if (isBlocked) {
          handlers.onViewItem?.(primary.itemSeq)
        } else {
          handlers.onManualReview?.(primary.itemSeq)
        }
      })
      .catch(() => undefined)
    return
  }
  void ElMessageBox.alert(message, title, {
    confirmButtonText: '关闭',
    type: isBlocked ? 'warning' : 'error',
    customClass: 'security-notice-box'
  }).catch(() => undefined)
}

export interface SecurityErrorActions {
  /** 修改输入（聚焦输入区） */
  onEditInput?: () => void
  /** 转人工批改/复核 */
  onManualReview?: () => void
  /** 返回图解列表 */
  onBackToList?: () => void
  /** 重新选择上传文件 */
  onReselectFile?: () => void
}

/**
 * 同步请求安全错误弹窗：由业务页面在 catch 中调用，
 * request.ts 已对安全错误码跳过全局 ElMessage，保证同一错误只出现一次。
 */
export function showSecurityErrorDialog(error: ApiError, actions: SecurityErrorActions = {}) {
  if (!isSecurityErrorCode(error.code)) {
    return false
  }
  const detail = error.message || '请求被安全检查拦截'
  if (error.reasonCode === 'AI_INPUT_BLOCKED') {
    ElMessageBox.confirm(`${detail}。该项未提交给 AI${actions.onManualReview ? '，原作答和成绩已保留' : ''}。`,
      'AI 指令已拦截', {
        confirmButtonText: '修改输入',
        cancelButtonText: '关闭',
        type: 'warning',
        customClass: 'security-notice-box'
      })
      .then(() => actions.onEditInput?.())
      .catch(() => undefined)
    return true
  }
  if (error.reasonCode === 'AI_OUTPUT_INVALID') {
    ElMessageBox.alert(`${detail}。结果未采用，已有内容保持不变。`, 'AI 结果未采用', {
      confirmButtonText: '关闭',
      type: 'error',
      customClass: 'security-notice-box'
    }).catch(() => undefined)
    return true
  }
  if (error.reasonCode === 'DATA_EXPORT_BLOCKED') {
    if (actions.onManualReview) {
      ElMessageBox.confirm(`${detail}。原作答已保留，建议转人工批改。`, '这份作答未发送给 AI', {
        confirmButtonText: '转人工批改',
        cancelButtonText: '关闭',
        type: 'warning',
        customClass: 'security-notice-box'
      })
        .then(() => actions.onManualReview?.())
        .catch(() => undefined)
    } else {
      void ElMessageBox.alert(`${detail}。原作答已保留。`, '这份作答未发送给 AI', {
        confirmButtonText: '关闭',
        type: 'warning',
        customClass: 'security-notice-box'
      }).catch(() => undefined)
    }
    return true
  }
  if (error.reasonCode === 'DOCX_REJECTED') {
    if (actions.onReselectFile) {
      ElMessageBox.confirm(`${detail}。文件未写入题库，也未进入文档解析。`, '文件未通过安全检查', {
        confirmButtonText: '重新选择文件',
        cancelButtonText: '关闭',
        type: 'error',
        customClass: 'security-notice-box'
      })
        .then(() => actions.onReselectFile?.())
        .catch(() => undefined)
    } else {
      void ElMessageBox.alert(`${detail}。文件未写入题库，也未进入文档解析。`, '文件未通过安全检查', {
        confirmButtonText: '关闭',
        type: 'error',
        customClass: 'security-notice-box'
      }).catch(() => undefined)
    }
    return true
  }
  if (error.reasonCode === 'RESOURCE_ACCESS_DENIED') {
    if (actions.onBackToList) {
      ElMessageBox.confirm(`${detail}。当前账号没有访问该资源的权限。`, '无法访问该资源', {
        confirmButtonText: '返回图解列表',
        cancelButtonText: '关闭',
        type: 'error',
        customClass: 'security-notice-box'
      })
        .then(() => actions.onBackToList?.())
        .catch(() => undefined)
    } else {
      void ElMessageBox.alert(`${detail}。当前账号没有访问该资源的权限。`, '无法访问该资源', {
        confirmButtonText: '关闭',
        type: 'error',
        customClass: 'security-notice-box'
      }).catch(() => undefined)
    }
    return true
  }
  return false
}
