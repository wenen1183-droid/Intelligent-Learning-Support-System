<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  createUser,
  deleteUser,
  getUser,
  pageClasses,
  pageUsers,
  resetUserPassword,
  updateUser
} from '@/api/admin'
import type { ClassItem, Role, UserCreateForm, UserItem } from '@/types/api'
import { roleOptions } from '@/utils/constants'
import { formatDateTime, roleLabel } from '@/utils/format'

const loading = ref(false)
const list = ref<UserItem[]>([])
const total = ref(0)
const classes = ref<ClassItem[]>([])
const query = reactive({ page: 1, size: 10, role: '', keyword: '', status: null as number | null })

const dialogVisible = ref(false)
const saving = ref(false)
const formRef = ref()
const editingId = ref<number | null>(null)
const form = reactive({
  account: '',
  realName: '',
  role: 'STUDENT' as Role,
  initialPassword: '',
  status: 1,
  classIds: [] as number[]
})

const resetVisible = ref(false)
const resetTarget = ref<UserItem | null>(null)
const resetPassword = ref('')

const rules = {
  account: [
    { required: true, message: '请输入账号', trigger: 'blur' },
    { pattern: /^[A-Za-z0-9_.-]+$/, message: '账号仅允许字母、数字、下划线、点、横线', trigger: 'blur' }
  ],
  realName: [{ required: true, message: '请输入姓名', trigger: 'blur' }],
  role: [{ required: true, message: '请选择角色', trigger: 'change' }],
  initialPassword: [
    { required: true, message: '请输入初始密码', trigger: 'blur' },
    { min: 8, max: 32, message: '初始密码长度需为 8-32 位', trigger: 'blur' },
    { pattern: /^(?=.*[A-Za-z])(?=.*\d).+$/, message: '初始密码需同时包含字母和数字', trigger: 'blur' }
  ]
}

async function load() {
  loading.value = true
  try {
    const data = await pageUsers({
      page: query.page,
      size: query.size,
      role: query.role || undefined,
      keyword: query.keyword || undefined,
      status: query.status ?? undefined
    })
    list.value = data.list
    total.value = data.total
  } finally {
    loading.value = false
  }
}

function openCreate() {
  editingId.value = null
  Object.assign(form, {
    account: '',
    realName: '',
    role: 'STUDENT' as Role,
    initialPassword: '',
    status: 1,
    classIds: []
  })
  dialogVisible.value = true
}

async function openEdit(row: UserItem) {
  const detail = await getUser(row.id)
  editingId.value = row.id
  Object.assign(form, {
    account: detail.account,
    realName: detail.realName,
    role: detail.role,
    initialPassword: '',
    status: detail.status,
    classIds: detail.classIds || []
  })
  dialogVisible.value = true
}

async function save() {
  await formRef.value.validate()
  if (form.role !== 'ADMIN' && !form.classIds.length) {
    ElMessage.warning('学生/教师必须绑定班级')
    return
  }
  saving.value = true
  try {
    if (editingId.value) {
      await updateUser(editingId.value, {
        realName: form.realName,
        role: form.role,
        status: form.status,
        classIds: form.classIds
      })
      ElMessage.success('账号已更新')
    } else {
      const payload: UserCreateForm = {
        account: form.account,
        realName: form.realName,
        role: form.role,
        initialPassword: form.initialPassword,
        classIds: form.classIds
      }
      await createUser(payload)
      ElMessage.success('账号已创建')
    }
    dialogVisible.value = false
    await load()
  } finally {
    saving.value = false
  }
}

async function remove(row: UserItem) {
  await ElMessageBox.confirm(`确认禁用/删除账号「${row.account}」？`, '操作确认', { type: 'warning' })
  await deleteUser(row.id)
  ElMessage.success('已处理')
  await load()
}

function openReset(row: UserItem) {
  resetTarget.value = row
  resetPassword.value = ''
  resetVisible.value = true
}

async function doReset() {
  if (!resetTarget.value) return
  if (!/^(?=.*[A-Za-z])(?=.*\d).{8,32}$/.test(resetPassword.value)) {
    ElMessage.warning('新密码需 8-32 位且同时包含字母和数字')
    return
  }
  await resetUserPassword(resetTarget.value.id, resetPassword.value)
  ElMessage.success('密码已重置')
  resetVisible.value = false
}

onMounted(async () => {
  const classPage = await pageClasses({ page: 1, size: 100 })
  classes.value = classPage.list
  await load()
})
</script>

<template>
  <div class="page">
    <h2 class="page-title">账号管理</h2>

    <div class="panel">
      <div class="filters">
        <el-input v-model="query.keyword" placeholder="账号/姓名" clearable />
        <el-select v-model="query.role" placeholder="角色" clearable>
          <el-option v-for="item in roleOptions" :key="item.value" :label="item.label" :value="item.value" />
        </el-select>
        <el-select v-model="query.status" placeholder="状态" clearable>
          <el-option label="启用" :value="1" />
          <el-option label="禁用" :value="0" />
        </el-select>
        <el-button type="primary" @click="query.page = 1; load()">查询</el-button>
        <el-button @click="openCreate">新增账号</el-button>
      </div>

      <el-table v-loading="loading" :data="list" empty-text="暂无账号">
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column prop="account" label="账号" width="140" />
        <el-table-column prop="realName" label="姓名" width="120" />
        <el-table-column label="角色" width="100">
          <template #default="{ row }">{{ roleLabel(row.role) }}</template>
        </el-table-column>
        <el-table-column label="状态" width="90">
          <template #default="{ row }">
            <el-tag :type="row.status === 1 ? 'success' : 'info'" size="small">
              {{ row.status === 1 ? '启用' : '禁用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="最近登录" width="170">
          <template #default="{ row }">{{ formatDateTime(row.lastLoginAt) }}</template>
        </el-table-column>
        <el-table-column label="创建时间" width="170">
          <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="220" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
            <el-button link type="primary" @click="openReset(row)">重置密码</el-button>
            <el-button link type="danger" @click="remove(row)">禁用</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="table-footer">
        <el-pagination
          v-model:current-page="query.page"
          v-model:page-size="query.size"
          :total="total"
          layout="total, prev, pager, next"
          @current-change="load"
        />
      </div>
    </div>

    <el-dialog v-model="dialogVisible" :title="editingId ? '编辑账号' : '新增账号'" width="600px" destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="100px">
        <el-form-item label="账号" prop="account">
          <el-input v-model="form.account" :disabled="Boolean(editingId)" placeholder="字母、数字、下划线、点、横线" />
        </el-form-item>
        <el-form-item label="姓名" prop="realName">
          <el-input v-model="form.realName" />
        </el-form-item>
        <el-form-item label="角色" prop="role">
          <el-select v-model="form.role" style="width: 100%">
            <el-option v-for="item in roleOptions" :key="item.value" :label="item.label" :value="item.value" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="!editingId" label="初始密码" prop="initialPassword">
          <el-input v-model="form.initialPassword" type="password" show-password placeholder="8-32 位，需含字母和数字" />
        </el-form-item>
        <el-form-item v-if="editingId" label="状态">
          <el-switch v-model="form.status" :active-value="1" :inactive-value="0" active-text="启用" inactive-text="禁用" />
        </el-form-item>
        <el-form-item label="绑定班级">
          <el-select v-model="form.classIds" multiple filterable placeholder="学生/教师必须绑定班级" style="width: 100%">
            <el-option v-for="item in classes" :key="item.id" :label="item.name" :value="item.id" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="resetVisible" title="重置密码" width="460px" destroy-on-close>
      <el-form label-width="90px">
        <el-form-item label="账号">{{ resetTarget?.account }}</el-form-item>
        <el-form-item label="新密码">
          <el-input v-model="resetPassword" type="password" show-password placeholder="8-32 位，需含字母和数字" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="resetVisible = false">取消</el-button>
        <el-button type="primary" @click="doReset">确认重置</el-button>
      </template>
    </el-dialog>
  </div>
</template>
