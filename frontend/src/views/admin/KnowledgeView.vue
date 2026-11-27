<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  createKnowledge,
  deleteKnowledge,
  knowledgeTree,
  updateKnowledge,
  updatePrerequisites
} from '@/api/knowledge'
import type { KnowledgeForm, KnowledgeNode } from '@/types/api'
import { flattenKnowledge } from '@/utils/knowledge'

// ====== 学科常量（系统暂无私立学科字典，保留可扩展） ======
const subjectOptions = [
  '数学',
  '语文',
  '英语',
  '物理',
  '化学',
  '生物',
  '历史',
  '地理',
  '政治'
]

const levelLabels = { 1: '学科', 2: '章', 3: '节', 4: '知识点' }

// ====== 数据加载 ======
const loading = ref(false)
const tree = ref<KnowledgeNode[]>([])
const query = reactive({ subject: '' })

async function load() {
  loading.value = true
  try {
    tree.value = await knowledgeTree({
      subject: query.subject || undefined
    })
  } finally {
    loading.value = false
  }
}

// ====== 树 → 扁平节点列表（给下拉 / 前置选择用） ======
type FlatNode = { id: number; label: string; level: number; subject?: string }
const allFlat = computed<FlatNode[]>(() => flatten(tree.value))

function flatten(nodes: KnowledgeNode[], subject?: string, prefix = ''): FlatNode[] {
  const result: FlatNode[] = []
  nodes.forEach((node) => {
    // 根节点（level=1）的 name 视为学科；子节点继承根的学科
    const effectiveSubject = node.level === 1 ? node.name : subject
    result.push({ id: node.id, label: `${prefix}${node.name}`, level: node.level, subject: effectiveSubject })
    if (node.children?.length) {
      result.push(...flatten(node.children, effectiveSubject, `${prefix}　`))
    }
  })
  return result
}

// 给表格行查所属学科（同上：祖先链上 level=1 的 name）
function rowSubject(row: KnowledgeNode): string {
  // 根节点自己就是学科
  if (row.level === 1) return row.name
  const parent = allFlat.value.find((n) => n.id === row.id)
  return parent?.subject ?? query.subject ?? '-'
}

// ====== 新增 / 编辑弹窗 ======
const formVisible = ref(false)
const editingId = ref<number | null>(null)
const editingDetail = ref<{ subject: string; parentId: number | null; prerequisites: number[] } | null>(null)
const form = reactive<KnowledgeForm>({
  parentId: null,
  subject: '',
  name: '',
  level: 1,
  textbookVersion: '',
  coreContent: '',
  sortNo: 0
})
const saving = ref(false)

// 父节点下拉（排除自身 + 所有子孙，防止成环）
const parentOptions = computed<FlatNode[]>(() => {
  if (!editingId.value) return allFlat.value
  const banned = collectDescendantIds(editingId.value, tree.value, new Set<number>([editingId.value]))
  return allFlat.value.filter((n) => !banned.has(n.id))
})

function collectDescendantIds(id: number, nodes: KnowledgeNode[], acc: Set<number>): Set<number> {
  for (const n of nodes) {
    if (n.id === id) {
      for (const c of n.children ?? []) {
        acc.add(c.id)
        collectDescendantIds(c.id, n.children ?? [], acc)
      }
    } else {
      collectDescendantIds(id, n.children ?? [], acc)
    }
  }
  return acc
}

// 选中父节点后，自动把 level 设为 parent.level + 1
function onParentChange(parentId: number | null) {
  if (!parentId) {
    form.level = 1
    return
  }
  const parent = allFlat.value.find((n) => n.id === parentId)
  if (parent) {
    form.level = Math.min(parent.level + 1, 4)
  }
}

function openCreate(parentId: number | null = null, defaultSubject = '') {
  editingId.value = null
  editingDetail.value = null
  Object.assign(form, {
    parentId,
    subject: defaultSubject || query.subject || '',
    name: '',
    level: 1,
    textbookVersion: '',
    coreContent: '',
    sortNo: 0
  })
  if (parentId) onParentChange(parentId)
  formVisible.value = true
}

function openEdit(row: KnowledgeNode & { subject?: string }) {
  editingId.value = row.id
  // 先把 subject 拿到：从 allFlat 里找不到（KnowledgeNode 本身没 subject 字段），
  // 所以 openDetail 时单独调用 detail 接口。
  // 这里先用临时占位，loadDetail 里回填。
  Object.assign(form, {
    parentId: null,
    subject: '',
    name: row.name,
    level: row.level,
    textbookVersion: row.textbookVersion || '',
    coreContent: '',
    sortNo: row.sortNo ?? 0
  })
  formVisible.value = true
  // 异步加载完整详情（subject / coreContent / prerequisiteIds）
  import('@/api/knowledge').then(async (api) => {
    const d = await api.knowledgeDetail(row.id)
    editingDetail.value = {
      subject: d.subject,
      parentId: d.parentId,
      prerequisites: d.prerequisites.map((p) => p.id)
    }
    form.parentId = d.parentId
    form.subject = d.subject
    form.level = d.level
    form.coreContent = d.coreContent || ''
    form.textbookVersion = d.textbookVersion || ''
  })
}

async function save() {
  if (!form.subject.trim()) {
    ElMessage.warning('请选择学科')
    return
  }
  if (!form.name.trim()) {
    ElMessage.warning('请填写知识点名称')
    return
  }
  if (![1, 2, 3, 4].includes(form.level)) {
    ElMessage.warning('层级必须是 1-4（学科 / 章 / 节 / 知识点）')
    return
  }
  saving.value = true
  try {
    const payload: KnowledgeForm = {
      parentId: form.parentId ?? null,
      subject: form.subject.trim(),
      name: form.name.trim(),
      level: form.level,
      textbookVersion: form.textbookVersion?.trim() || undefined,
      coreContent: form.coreContent?.trim() || undefined,
      sortNo: form.sortNo ?? 0
    }
    if (editingId.value) {
      await updateKnowledge(editingId.value, payload)
      ElMessage.success('已更新')
    } else {
      await createKnowledge(payload)
      ElMessage.success('已新增')
    }
    formVisible.value = false
    await load()
  } catch (e: any) {
    const body = e?.response?.data
    ElMessage.error(body?.message || '保存失败')
  } finally {
    saving.value = false
  }
}

async function doDelete(row: KnowledgeNode) {
  await ElMessageBox.confirm(
    `确认删除知识点「${row.name}」？被下级/试题/前置引用时后端会拒绝删除。`,
    '删除确认',
    { type: 'warning' }
  )
  try {
    await deleteKnowledge(row.id)
    ElMessage.success('已删除')
    await load()
  } catch (e: any) {
    const body = e?.response?.data
    ElMessage.warning(body?.message || '无法删除')
  }
}

// ====== 前置关系抽屉 ======
const prereqVisible = ref(false)
const prereqTargetId = ref<number | null>(null)
const prereqTargetName = ref('')
const prereqSelected = ref<number[]>([])
const prereqLoading = ref(false)
const prereqTreeRef = ref<any>(null)

// el-tree check-strictly 模式下，check 事件返回 { checkedKeys, checkedNodes, halfCheckedKeys }
function onPrereqCheck({ checkedKeys }: { checkedKeys: number[] }) {
  prereqSelected.value = checkedKeys.filter((id) => id !== prereqTargetId.value)
}

async function openPrerequisites(row: KnowledgeNode) {
  prereqTargetId.value = row.id
  prereqTargetName.value = row.name
  prereqLoading.value = true
  prereqVisible.value = true
  try {
    const d = await import('@/api/knowledge').then((api) => api.knowledgeDetail(row.id))
    prereqSelected.value = d.prerequisites.map((p) => p.id)
  } finally {
    prereqLoading.value = false
  }
}

async function savePrerequisites() {
  if (!prereqTargetId.value) return
  try {
    await updatePrerequisites(prereqTargetId.value, prereqSelected.value)
    ElMessage.success('前置关系已保存')
    prereqVisible.value = false
  } catch (e: any) {
    const body = e?.response?.data
    ElMessage.error(body?.message || '保存失败')
  }
}

onMounted(load)
</script>

<template>
  <div class="page">
    <h2 class="page-title">知识点管理</h2>

    <div class="panel">
      <div class="filters">
        <el-select v-model="query.subject" placeholder="学科" clearable style="width: 160px">
          <el-option v-for="s in subjectOptions" :key="s" :label="s" :value="s" />
        </el-select>
        <el-button type="primary" @click="load">查询</el-button>
        <el-button @click="openCreate(null, query.subject)">
          新增根节点
        </el-button>
        <span class="muted small">
          层级规则：1 学科 / 2 章 / 3 节 / 4 知识点；子节点层级 = 父 + 1，且学科必须一致
        </span>
      </div>

      <el-table
        v-loading="loading"
        :data="tree"
        row-key="id"
        :tree-props="{ children: 'children', hasChildren: 'hasChildren' }"
        empty-text="暂无知识点，请先新增根节点（学科）"
        :default-expand-all="true"
      >
        <el-table-column prop="name" label="知识点名称" min-width="260">
          <template #default="{ row }">
            <span class="tree-name">
              {{ row.name }}
              <el-tag :type="['', '', 'info', 'warning', 'success'][row.level]" size="small" effect="light" style="margin-left: 8px">
                {{ levelLabels[row.level as 1 | 2 | 3 | 4] }}
              </el-tag>
            </span>
          </template>
        </el-table-column>
        <el-table-column label="学科" width="120">
          <template #default="{ row }">{{ rowSubject(row) }}</template>
        </el-table-column>
        <el-table-column prop="textbookVersion" label="教材版本" width="140">
          <template #default="{ row }">{{ row.textbookVersion || '-' }}</template>
        </el-table-column>
        <el-table-column prop="sortNo" label="排序" width="80" />
        <el-table-column prop="children" label="子节点数" width="100">
          <template #default="{ row }">{{ row.children?.length ?? 0 }}</template>
        </el-table-column>
        <el-table-column label="操作" width="340" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="openCreate(row.id, allFlat.find((n) => n.id === row.id)?.subject)">
              增加子节点
            </el-button>
            <el-button link type="primary" @click="openEdit(row)">编辑</el-button>
            <el-button link type="primary" @click="openPrerequisites(row)">前置关系</el-button>
            <el-button link type="danger" @click="doDelete(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <!-- 新增 / 编辑弹窗 -->
    <el-dialog
      v-model="formVisible"
      :title="editingId ? '编辑知识点' : '新增知识点'"
      width="560px"
      destroy-on-close
    >
      <el-form :model="form" label-width="110px" label-position="right">
        <el-form-item label="上级节点">
          <el-select
            v-model="form.parentId"
            clearable
            placeholder="留空 = 根节点（学科）"
            style="width: 100%"
            @change="onParentChange"
          >
            <el-option v-for="n in parentOptions" :key="n.id" :label="n.label" :value="n.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="学科" required>
          <el-select
            v-model="form.subject"
            filterable
            allow-create
            placeholder="如：数学、高中数学"
            style="width: 100%"
          >
            <el-option v-for="s in subjectOptions" :key="s" :label="s" :value="s" />
          </el-select>
          <div class="form-tip">
            若指定了上级节点，学科必须与上级一致；允许输入系统之外的学科名
          </div>
        </el-form-item>
        <el-form-item label="名称" required>
          <el-input v-model="form.name" placeholder="如：三角函数、正弦定理" />
        </el-form-item>
        <el-form-item label="层级" required>
          <el-radio-group v-model="form.level">
            <el-radio :value="1">1 学科</el-radio>
            <el-radio :value="2">2 章</el-radio>
            <el-radio :value="3">3 节</el-radio>
            <el-radio :value="4">4 知识点</el-radio>
          </el-radio-group>
          <div class="form-tip">
            指定上级节点后，层级会自动 = 上级层级 + 1；后端会强校验
          </div>
        </el-form-item>
        <el-form-item label="教材版本">
          <el-input v-model="form.textbookVersion" placeholder="如：人教版 2024" />
        </el-form-item>
        <el-form-item label="排序号">
          <el-input-number v-model="form.sortNo" :min="0" :max="999" style="width: 180px" />
        </el-form-item>
        <el-form-item label="核心内容">
          <el-input
            v-model="form.coreContent"
            type="textarea"
            :rows="3"
            placeholder="该知识点的核心讲解要点（可选）"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="formVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </template>
    </el-dialog>

    <!-- 前置关系抽屉 -->
    <el-drawer v-model="prereqVisible" :title="`前置知识点 · ${prereqTargetName}`" size="520px">
      <div v-if="prereqLoading">加载中…</div>
      <div v-else-if="allFlat.length === 0" class="muted">
        暂无可选知识点，请先在知识点管理创建知识点体系
      </div>
      <div v-else>
        <el-alert type="info" :closable="false" show-icon style="margin-bottom: 12px">
          <template #title>
            勾选必须先掌握的前置知识点，保存时会全量覆盖
          </template>
        </el-alert>
        <el-tree
          ref="prereqTreeRef"
          :data="tree"
          node-key="id"
          :props="{ label: 'name', children: 'children' }"
          show-checkbox
          check-strictly
          :default-checked-keys="prereqSelected"
          :default-expand-all="true"
          @check="onPrereqCheck"
        />
      </div>
      <template #footer>
        <el-button @click="prereqVisible = false">取消</el-button>
        <el-button type="primary" @click="savePrerequisites">保存前置关系</el-button>
      </template>
    </el-drawer>
  </div>
</template>

<script lang="ts">
// 单独一个 script 块暴露 ref（setup 里通过 import 直接引用也可，这里留着备用）
</script>

<style scoped>
.muted {
  color: #909399;
}
.small {
  font-size: 12px;
}
.tree-name {
  display: inline-flex;
  align-items: center;
}
.form-tip {
  margin-top: 4px;
  color: #909399;
  font-size: 12px;
  line-height: 1.5;
}
</style>
