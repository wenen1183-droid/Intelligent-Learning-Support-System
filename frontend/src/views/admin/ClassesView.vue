<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  addClassMember,
  classMembers,
  createClass,
  deleteClass,
  pageClasses,
  pageUsers,
  removeClassMember,
  updateClass
} from '@/api/admin'
import type { ClassForm, ClassItem, ClassMember, Role, UserItem } from '@/types/api'
import { formatDateTime, roleLabel } from '@/utils/format'

const loading = ref(false)
const list = ref<ClassItem[]>([])
const total = ref(0)
const query = reactive({ page: 1, size: 10, keyword: '' })

const teachers = ref<UserItem[]>([])

const dialogVisible = ref(false)
const saving = ref(false)
const formRef = ref()
const editingId = ref<number | null>(null)
const form = reactive<ClassForm>({
  name: '',
  grade: '',
  schoolYear: '',
  headTeacherId: null
})

const rules = {
  name: [{ required: true, message: '请输入班级名称', trigger: 'blur' }],
  grade: [{ required: true, message: '请输入年级', trigger: 'blur' }]
}

const drawerVisible = ref(false)
const currentClass = ref<ClassItem | null>(null)
const members = ref<ClassMember[]>([])
const memberRoleFilter = ref('')
const memberLoading = ref(false)

const addVisible = ref(false)
const addForm = reactive({ userId: null as number | null, memberRole: 'STUDENT' })
const candidateLoading = ref(false)
const candidates = ref<UserItem[]>([])

async function load() {
  loading.value = true
  try {
    const data = await pageClasses({
      page: query.page,
      size: query.size,
      keyword: query.keyword || undefined
    })
    list.value = data.list
    total.value = data.total
  } finally {
    loading.value = false
  }
}

function openCreate() {
  editingId.value = null
  Object.assign(form, { name: '', grade: '', schoolYear: '', headTeacherId: null })
  dialogVisible.value = true
}

function openEdit(row: ClassItem) {
  editingId.value = row.id
  Object.assign(form, {
    name: row.name,
    grade: row.grade,
    schoolYear: row.schoolYear || '',
    headTeacherId: row.headTeacherId
  })
  dialogVisible.value = true
}

async function save() {
  await formRef.value.validate()
  saving.value = true
  try {
    const payload: ClassForm = {
      name: form.name,
      grade: form.grade,
      schoolYear: form.schoolYear || undefined,
      headTeacherId: form.headTeacherId ?? null
    }
    if (editingId.value) {
      await updateClass(editingId.value, payload)
      ElMessage.success('班级已更新')
    } else {
      await createClass(payload)
      ElMessage.success('班级已创建')
    }
    dialogVisible.value = false
    await load()
  } finally {
    saving.value = false
  }
}

async function disable(row: ClassItem) {
  await ElMessageBox.confirm(`确认禁用班级「${row.name}」？禁用后学生将无法继续使用该班级。`, '操作确认', {
    type: 'warning'
  })
  await deleteClass(row.id)
  ElMessage.success('班级已禁用')
  await load()
}

async function openMembers(row: ClassItem) {
  currentClass.value = row
  drawerVisible.value = true
  memberRoleFilter.value = ''
  await loadMembers()
}

async function loadMembers() {
  if (!currentClass.value) return
  memberLoading.value = true
  try {
    members.value = await classMembers(currentClass.value.id, memberRoleFilter.value || undefined)
  } finally {
    memberLoading.value = false
  }
}

async function openAddMember() {
  addForm.userId = null
  addForm.memberRole = 'STUDENT'
  candidates.value = []
  addVisible.value = true
  await searchCandidates('')
}

async function searchCandidates(keyword: string) {
  candidateLoading.value = true
  try {
    const data = await pageUsers({
      page: 1,
      size: 20,
      role: addForm.memberRole,
      keyword: keyword || undefined
    })
    candidates.value = data.list
  } finally {
    candidateLoading.value = false
  }
}

async function submitAddMember() {
  if (!currentClass.value || !addForm.userId) {
    ElMessage.warning('请选择要加入的成员')
    return
  }
  await addClassMember(currentClass.value.id, addForm.userId, addForm.memberRole)
  ElMessage.success('成员已加入班级')
  addVisible.value = false
  await Promise.all([loadMembers(), load()])
}

async function removeMember(row: ClassMember) {
  if (!currentClass.value) return
  await ElMessageBox.confirm(`确认将「${row.realName}」移出班级？`, '操作确认', { type: 'warning' })
  await removeClassMember(currentClass.value.id, row.userId)
  ElMessage.success('成员已移出')
  await Promise.all([loadMembers(), load()])
}

onMounted(async () => {
  const data = await pageUsers({ page: 1, size: 100, role: 'TEACHER' as Role })
  teachers.value = data.list
  await load()
})
</script>

<template>
  <div class="page">
    <h2 class="page-title">班级管理</h2>

    <div class="panel">
      <div class="filters">
        <el-input v-model="query.keyword" placeholder="班级名称/年级" clearable />
        <el-button type="primary" @click="query.page = 1; load()">查询</el-button>
        <el-button @click="openCreate">新建班级</el-button>
      </div>

      <el-table v-loading="loading" :data="list" empty-text="暂无班级">
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column prop="name" label="班级名称" min-width="140" />
        <el-table-column prop="grade" label="年级" width="110" />
        <el-table-column prop="schoolYear" label="学年" width="120">
          <template #default="{ row }">{{ row.schoolYear || '-' }}</template>
        </el-table-column>
        <el-table-column prop="headTeacherName" label="班主任" width="120">
          <template #default="{ row }">{{ row.headTeacherName || '-' }}</template>
        </el-table-column>
        <el-table-column prop="studentCount" label="学生数" width="90" />
        <el-table-column label="状态" width="90">
          <template #default="{ row }">
            <el-tag :type="row.status === 1 ? 'success' : 'info'" size="small">
              {{ row.status === 1 ? '启用' : '禁用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="220" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openMembers(row)">成员</el-button>
            <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
            <el-button link type="danger" @click="disable(row)">禁用</el-button>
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

    <el-dialog v-model="dialogVisible" :title="editingId ? '编辑班级' : '新建班级'" width="520px" destroy-on-close>
      <el-form ref="formRef" :model="form" :rules="rules" label-width="100px">
        <el-form-item label="班级名称" prop="name">
          <el-input v-model="form.name" placeholder="如：高一(3)班" />
        </el-form-item>
        <el-form-item label="年级" prop="grade">
          <el-input v-model="form.grade" placeholder="如：高一" />
        </el-form-item>
        <el-form-item label="学年">
          <el-input v-model="form.schoolYear" placeholder="如：2026-2027" />
        </el-form-item>
        <el-form-item label="班主任">
          <el-select v-model="form.headTeacherId" clearable filterable placeholder="可选" style="width: 100%">
            <el-option
              v-for="item in teachers"
              :key="item.id"
              :label="`${item.realName}（${item.account}）`"
              :value="item.id"
            />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </template>
    </el-dialog>

    <el-drawer v-model="drawerVisible" :title="`班级成员 · ${currentClass?.name || ''}`" size="620px">
      <div class="filters">
        <el-select v-model="memberRoleFilter" placeholder="成员角色" clearable @change="loadMembers">
          <el-option label="学生" value="STUDENT" />
          <el-option label="教师" value="TEACHER" />
        </el-select>
        <el-button type="primary" @click="openAddMember">添加成员</el-button>
      </div>

      <el-table v-loading="memberLoading" :data="members" empty-text="暂无成员">
        <el-table-column prop="account" label="账号" width="130" />
        <el-table-column prop="realName" label="姓名" width="110" />
        <el-table-column label="成员角色" width="100">
          <template #default="{ row }">{{ roleLabel(row.memberRole) }}</template>
        </el-table-column>
        <el-table-column label="加入时间" width="170">
          <template #default="{ row }">{{ formatDateTime(row.joinedAt) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="90">
          <template #default="{ row }">
            <el-button link type="danger" @click="removeMember(row)">移出</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-drawer>

    <el-dialog v-model="addVisible" title="添加班级成员" width="480px" destroy-on-close>
      <el-form label-width="90px">
        <el-form-item label="成员角色">
          <el-select v-model="addForm.memberRole" style="width: 100%" @change="searchCandidates('')">
            <el-option label="学生" value="STUDENT" />
            <el-option label="教师" value="TEACHER" />
          </el-select>
        </el-form-item>
        <el-form-item label="选择成员">
          <el-select
            v-model="addForm.userId"
            filterable
            remote
            :remote-method="searchCandidates"
            :loading="candidateLoading"
            placeholder="输入账号或姓名搜索"
            style="width: 100%"
          >
            <el-option
              v-for="item in candidates"
              :key="item.id"
              :label="`${item.realName}（${item.account}）`"
              :value="item.id"
            />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="addVisible = false">取消</el-button>
        <el-button type="primary" @click="submitAddMember">确认添加</el-button>
      </template>
    </el-dialog>
  </div>
</template>
