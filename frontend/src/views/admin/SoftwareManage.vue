<template>
  <div class="software-manage">
    <div class="head">
      <div>
        <h2>软件库管理</h2>
        <p class="sub">上传安装包并维护信息；用户端「软件库」可浏览、下载、安装。</p>
      </div>
      <div class="actions">
        <el-input v-model="keyword" placeholder="搜索名称/简介" clearable style="width: 220px" @keyup.enter="reload" />
        <el-button @click="reload">搜索</el-button>
        <el-button type="primary" @click="openCreate">上传软件</el-button>
      </div>
    </div>

    <el-table v-loading="loading" :data="rows" :empty-text="loading ? '加载中…' : '暂无数据'" border stripe>
      <el-table-column label="软件" min-width="220">
        <template #default="{ row }">
          <div class="soft-cell">
            <el-image v-if="row.iconUrl" :src="row.iconUrl" fit="cover" class="icon" />
            <div v-else class="icon placeholder">{{ (row.name || '?').slice(0, 1) }}</div>
            <div>
              <div class="name">{{ row.name }}</div>
              <div class="desc">{{ row.summary || '—' }}</div>
            </div>
          </div>
        </template>
      </el-table-column>
      <el-table-column label="平台" width="100">
        <template #default="{ row }">
          <el-tag size="small" :type="row.platform === 'ANDROID' ? 'success' : row.platform === 'WINDOWS' ? 'primary' : 'info'">
            {{ platformLabel(row.platform) }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="category" label="分类" width="110" />
      <el-table-column prop="versionName" label="版本" width="110" />
      <el-table-column label="大小" width="100">
        <template #default="{ row }">{{ fmtSize(row.fileSize) }}</template>
      </el-table-column>
      <el-table-column prop="downloadCount" label="下载" width="90" />
      <el-table-column label="状态" width="90">
        <template #default="{ row }">
          <el-tag :type="row.enabled ? 'success' : 'info'" size="small">{{ row.enabled ? '已上架' : '已下架' }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="220" fixed="right">
        <template #default="{ row }">
          <el-button size="small" @click="openEdit(row)">编辑</el-button>
          <el-button size="small" :type="row.enabled ? 'warning' : 'success'" plain @click="toggle(row)">
            {{ row.enabled ? '下架' : '上架' }}
          </el-button>
          <el-button size="small" type="danger" plain @click="remove(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>

    <div class="pager" v-if="!loading">
      <el-pagination
        layout="prev, pager, next, total"
        :total="total"
        :page-size="size"
        :current-page="page + 1"
        @current-change="(p) => { page = p - 1; load() }"
      />
    </div>

    <el-dialog v-model="dialog" :title="form.id ? '编辑软件' : '上传软件'" width="640px" @closed="resetForm">
      <el-form label-width="96px">
        <el-form-item label="名称" required>
          <el-input v-model="form.name" maxlength="120" placeholder="如：企业微信" />
        </el-form-item>
        <el-form-item label="简介">
          <el-input v-model="form.summary" maxlength="500" placeholder="一句话说明用途" />
        </el-form-item>
        <el-form-item label="平台">
          <el-radio-group v-model="form.platform">
            <el-radio-button value="ANDROID">Android</el-radio-button>
            <el-radio-button value="WINDOWS">Windows</el-radio-button>
            <el-radio-button value="OTHER">其它</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="分类">
          <el-input v-model="form.category" placeholder="如：办公 / 开发 / 工具" />
        </el-form-item>
        <el-form-item label="版本名">
          <el-input v-model="form.versionName" style="width: 180px" placeholder="1.0.0" />
        </el-form-item>
        <el-form-item label="版本号">
          <el-input-number v-model="form.versionCode" :min="1" />
          <span class="hint">用于 App 判断是否有新版本（整数，越大越新）</span>
        </el-form-item>
        <el-form-item label="安装包" required>
          <div class="upload-box">
            <el-upload :show-file-list="false" :auto-upload="false" :disabled="uploading" :on-change="onPick">
              <el-button :loading="uploading">{{ uploading ? `上传中 ${progress}%` : (form.fileUrl ? '重新上传' : '选择文件') }}</el-button>
            </el-upload>
            <span v-if="form.fileUrl" class="file-ok">已上传：{{ form.fileUrl.split('/').pop() }}（{{ fmtSize(form.fileSize) }}）</span>
          </div>
          <el-progress v-if="uploading" :percentage="progress" :stroke-width="6" style="width: 100%; margin-top: 8px" />
        </el-form-item>
        <el-form-item label="图标">
          <el-upload :show-file-list="false" :auto-upload="false" :on-change="onPickIcon">
            <el-button>选择图片</el-button>
          </el-upload>
          <el-image v-if="form.iconUrl" :src="form.iconUrl" class="icon-preview" fit="cover" />
        </el-form-item>
        <el-form-item label="发布者">
          <el-input v-model="form.publisher" style="width: 220px" placeholder="如：信息中心" />
        </el-form-item>
        <el-form-item label="说明">
          <el-input v-model="form.description" type="textarea" :rows="3" placeholder="功能介绍 / 更新日志" />
        </el-form-item>
        <el-form-item label="排序">
          <el-input-number v-model="form.sortOrder" :min="0" />
          <span class="hint">数值越大越靠前</span>
        </el-form-item>
        <el-form-item label="上架">
          <el-switch v-model="form.enabled" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button :disabled="saving || uploading" @click="dialog = false">取消</el-button>
        <el-button type="primary" :loading="saving" :disabled="uploading" @click="save">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  adminListSoftware, adminCreateSoftware, adminUpdateSoftware,
  adminToggleSoftware, adminDeleteSoftware, uploadSoftwareFile
} from '../../api/software'
import { uploadManagedFile } from '../../api/file'

const rows = ref([])
const total = ref(0)
const page = ref(0)
const size = 20
const keyword = ref('')
const loading = ref(true)
const dialog = ref(false)
const saving = ref(false)
const uploading = ref(false)
const progress = ref(0)

const form = reactive(emptyForm())

function emptyForm() {
  return {
    id: null, name: '', summary: '', description: '', category: '常用工具',
    platform: 'ANDROID', versionName: '', versionCode: 1, fileUrl: '', fileSize: 0,
    checksum: '', iconUrl: '', publisher: '', enabled: true, sortOrder: 0
  }
}

function platformLabel(p) {
  return p === 'ANDROID' ? 'Android' : p === 'WINDOWS' ? 'Windows' : '其它'
}
function fmtSize(n) {
  if (!n) return '—'
  if (n < 1024) return n + ' B'
  if (n < 1024 * 1024) return (n / 1024).toFixed(0) + ' KB'
  return (n / 1024 / 1024).toFixed(1) + ' MB'
}

async function load() {
  loading.value = true
  try {
    const resp = await adminListSoftware({ page: page.value, size, keyword: keyword.value })
    const r = resp?.data || resp || {}
    rows.value = r.content || []
    total.value = r.totalElements || 0
  } catch (e) {
    ElMessage.error(e.response?.data?.error || '加载失败')
  } finally {
    loading.value = false
  }
}
function reload() { page.value = 0; load() }
onMounted(load)

function resetForm() { Object.assign(form, emptyForm()); progress.value = 0 }
function openCreate() { resetForm(); dialog.value = true }
function openEdit(row) { resetForm(); Object.assign(form, row); dialog.value = true }

async function onPick(file) {
  const raw = file.raw
  if (!raw) return
  const ok = /\.(apk|exe|msi|zip|dmg|pkg)$/i.test(raw.name)
  if (!ok) { ElMessage.warning('仅支持 apk / exe / msi / zip / dmg / pkg'); return }
  uploading.value = true
  progress.value = 0
  try {
    const resp = await uploadSoftwareFile(raw, (p) => { progress.value = p })
    const url = resp?.data?.url || resp?.url
    if (!url) throw new Error('上传未返回地址')
    form.fileUrl = url
    form.fileSize = raw.size
    if (!form.name) form.name = raw.name.replace(/\.[^.]+$/, '')
    form.checksum = await sha256Of(raw)   // 校验值随包一起存，用户下载后可核对
    // 按安装包后缀自动识别平台，少点一次切换
    const lower = raw.name.toLowerCase()
    if (lower.endsWith('.apk')) form.platform = 'ANDROID'
    else if (lower.endsWith('.exe') || lower.endsWith('.msi')) form.platform = 'WINDOWS'
  } catch (e) {
    ElMessage.error(emsg(e, '上传失败'))
  } finally {
    uploading.value = false
  }
}

async function onPickIcon(file) {
  const raw = file.raw
  if (!raw || uploading.value) return
  if (!/^image\/(png|jpe?g|webp|gif)$/i.test(raw.type)) { ElMessage.warning('图标仅支持 png / jpg / webp / gif'); return }
  if (raw.size > 2 * 1024 * 1024) { ElMessage.warning('图标不能超过 2MB'); return }
  uploading.value = true
  try {
    // 图标走通用上传（只收图片/音视频/PDF）；软件专用上传接口只认安装包扩展名
    const resp = await uploadManagedFile(raw)
    form.iconUrl = resp?.data?.url || resp?.url || ''
  } catch (e) {
    ElMessage.error(emsg(e, '图标上传失败'))
  } finally {
    uploading.value = false
  }
}

/** 取后端返回的业务错误文案：axios 的 e.message 只有「Request failed with status code 400」 */
function emsg(e, fallback) {
  return e?.response?.data?.error || e?.message || fallback
}

/** 计算安装包 SHA-256（≤200MB 才算，避免把超大文件整包读进内存） */
async function sha256Of(file) {
  if (!window.crypto?.subtle || file.size > 200 * 1024 * 1024) return ''
  try {
    const buf = await file.arrayBuffer()
    const hash = await crypto.subtle.digest('SHA-256', buf)
    return Array.from(new Uint8Array(hash)).map((b) => b.toString(16).padStart(2, '0')).join('')
  } catch { return '' }
}

async function save() {
  if (!form.name.trim()) return ElMessage.warning('请填写名称')
  if (!form.fileUrl) return ElMessage.warning('请先上传安装包')
  saving.value = true
  try {
    if (form.id) await adminUpdateSoftware(form.id, form)
    else await adminCreateSoftware(form)
    ElMessage.success('已保存')
    dialog.value = false
    reload()
  } catch (e) {
    ElMessage.error(e.response?.data?.error || '保存失败')
  } finally {
    saving.value = false
  }
}

async function toggle(row) {
  try {
    await adminToggleSoftware(row.id, !row.enabled)
    row.enabled = !row.enabled
  } catch (e) {
    ElMessage.error(e.response?.data?.error || '操作失败')
  }
}

async function remove(row) {
  try {
    await ElMessageBox.confirm(`确定删除「${row.name}」？`, '提示', { type: 'warning' })
    await adminDeleteSoftware(row.id)
    ElMessage.success('已删除')
    // 删掉的是本页最后一条且不在第一页：回到上一页，别停在一页空表上
    if (rows.value.length === 1 && page.value > 0) page.value--
    load()
  } catch (e) {
    if (e !== 'cancel') ElMessage.error(e.response?.data?.error || '删除失败')
  }
}
</script>

<style scoped>
.software-manage { padding: 16px; }
.head { display: flex; justify-content: space-between; align-items: flex-start; margin-bottom: 12px; gap: 12px; flex-wrap: wrap; }
.head h2 { margin: 0 0 4px; font-size: 18px; }
.sub { margin: 0; color: var(--el-text-color-secondary); font-size: 12.5px; }
.actions { display: flex; gap: 8px; align-items: center; }
.soft-cell { display: flex; gap: 10px; align-items: center; }
.icon { width: 36px; height: 36px; border-radius: 8px; flex: none; }
.icon.placeholder { display: grid; place-items: center; background: var(--el-fill-color); color: var(--el-text-color-secondary); font-weight: 700; }
.name { font-weight: 600; font-size: 13.5px; }
.desc { font-size: 11.5px; color: var(--el-text-color-secondary); max-width: 340px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.pager { margin-top: 12px; display: flex; justify-content: flex-end; }
.upload-box { display: flex; align-items: center; flex-wrap: wrap; gap: 10px; width: 100%; }
.file-ok { font-size: 12px; color: var(--el-color-success); word-break: break-all; }
.icon-preview { width: 40px; height: 40px; border-radius: 8px; margin-left: 10px; }
.hint { margin-left: 8px; color: var(--el-text-color-secondary); font-size: 12px; }
</style>
