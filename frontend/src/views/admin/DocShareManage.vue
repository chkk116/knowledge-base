<script setup>
import { ref, onMounted, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { listAllShares, adminDeleteShare, adminSetCapacity, adminUpdateShareSecurity, getShareStorage,
  listPendingCapacityRequests, approveCapacityRequest, rejectCapacityRequest,
  listPendingCreateRequests, approveCreateRequest, rejectCreateRequest,
  listShareTrash, restoreShare } from '../../api/docShare'
import { useAuthStore } from '../../store/auth'
import { errMsg } from '../../utils/errMsg'

const auth = useAuthStore()
const GB = 1024 * 1024 * 1024
const formatGb = (b) => ((b || 0) / GB).toFixed(1) + ' GB'

const shares = ref([])
const loading = ref(true)   // 挂载即请求：初值 true，避免首帧闪「共 0 条」
const activeTab = ref('spaces')
// 回收站（N146：删空间改为软删，30 天内可恢复）
const trash = ref([])
const trashLoading = ref(false)
const restoringId = ref(null)
// 空间类型筛选：个人空间每人自动生成一个（全站 159 个同名），默认只看团队空间
const spaceType = ref('TEAM')

// 创建审批（仅完全管理员）
const createReqList = ref([])
const createReqLoading = ref(false)
const loadCreateReq = async () => {
  createReqLoading.value = true
  try {
    const { data } = await listPendingCreateRequests()
    createReqList.value = data || []
  } catch (e) {
    ElMessage.error('加载创建审批列表失败')
    createReqList.value = []
  } finally {
    createReqLoading.value = false
  }
}
const doApproveCreate = async (r) => {
  if (approveCreateSaving.value) return
  approveCreateSaving.value = true
  try {
    // N157：审批响应现在带 createdSpaceId，提示里直接把空间号给出来，
    // 管理员不用再去空间列表反查刚建的是哪一个
    const res = await approveCreateRequest(r.id)
    const sid = res?.createdSpaceId ?? res?.data?.createdSpaceId
    ElMessage.success(
      '已批准并创建空间：' + (r.requestedName || '') + (sid ? '（空间 #' + sid + '）' : '')
    )
    await loadCreateReq()
  } catch (e) {
    ElMessage.error(errMsg(e, '审批失败'))
  } finally {
    approveCreateSaving.value = false
  }
}
const openRejectCreate = (r) => {
  rejectTarget.value = r
  rejectCreate.value = true
  rejectComment.value = ''
}
const doRejectCreate = async () => {
  if (!rejectTarget.value) return
  rejectSaving.value = true
  try {
    await rejectCreateRequest(rejectTarget.value.id, rejectComment.value.trim())
    ElMessage.success('已驳回')
    rejectCreate.value = false
    await loadCreateReq()
  } catch (e) {
    ElMessage.error(errMsg(e, '驳回失败'))
  } finally {
    rejectSaving.value = false
  }
}

// 容量设置弹窗
const capDialog = ref(false)
const capTarget = ref(null)
const capGb = ref(null)
const capInfo = ref(null)
const capSaving = ref(false)

// 空间安全属性弹窗（完全管理员）
const secDialog = ref(false)
const secTarget = ref(null)
const secSaving = ref(false)
const secForm = ref({ noCopy: false, noCapture: false, watermark: false, noExport: false })
const spaceSecTags = (row) => {
  const tags = []
  if (row?.noCopy) tags.push('禁复制')
  if (row?.noCapture) tags.push('防截屏')
  if (row?.watermark) tags.push('水印')
  if (row?.noExport) tags.push('禁导出')
  return tags
}
const openSec = (row) => {
  secTarget.value = row
  secForm.value = {
    noCopy: !!row.noCopy,
    noCapture: !!row.noCapture,
    watermark: !!row.watermark,
    noExport: !!row.noExport,
  }
  secDialog.value = true
}
const saveSec = async () => {
  if (!secTarget.value) return
  secSaving.value = true
  try {
    const { data } = await adminUpdateShareSecurity(secTarget.value.id, { ...secForm.value })
    const item = shares.value.find(x => x.id === secTarget.value.id)
    if (item && data) {
      item.noCopy = !!data.noCopy
      item.noCapture = !!data.noCapture
      item.watermark = !!data.watermark
      item.noExport = !!data.noExport
    }
    ElMessage.success('空间安全属性已更新')
    secDialog.value = false
  } catch (e) {
    ElMessage.error(errMsg(e, '保存空间安全属性失败'))
  } finally {
    secSaving.value = false
  }
}

const load = async () => {
  loading.value = true
  try {
    const { data } = await listAllShares(spaceType.value)
    shares.value = data || []
  } catch (e) {
    ElMessage.error('加载失败')
  } finally {
    loading.value = false
  }
}

const openCap = (row) => {
  capTarget.value = row
  capGb.value = row.capacity ? Number((row.capacity / GB).toFixed(1)) : null
  capInfo.value = null
  getShareStorage(row.id).then(({ data }) => { capInfo.value = data }).catch(() => {})
  capDialog.value = true
}

const saveCap = async () => {
  capSaving.value = true
  try {
    const capacity = capGb.value ? Math.round(capGb.value * GB) : 0
    await adminSetCapacity(capTarget.value.id, capacity)
    ElMessage.success(capacity ? '已设置空间容量' : '已取消空间容量上限')
    capDialog.value = false
    await load()
  } catch (e) {
    ElMessage.error(errMsg(e, '设置失败'))
  } finally {
    capSaving.value = false
  }
}

const remove = async (row) => {
  try {
    await ElMessageBox.confirm('确定删除「' + row.name + '」？空间会移入回收站，30 天内可在「回收站」页签恢复。', '提示', { type: 'warning' })
  } catch { return }
  try {
    await adminDeleteShare(row.id)
    ElMessage.success('已删除')
    await load()
  } catch (e) {
    ElMessage.error(errMsg(e, '删除失败'))
  }
}

// ---------- 扩容审批（仅完全管理员） ----------
const capReqList = ref([])
const capReqLoading = ref(false)
const rejectDialog = ref(false)
const rejectTarget = ref(null)
const rejectComment = ref('')
const rejectSaving = ref(false)
const rejectCreate = ref(false)
const approveCreateSaving = ref(false)
const approveCapSaving = ref(false)

function fmtSize(n) {
  if (!n && n !== 0) return '—'
  const GB = 1024 * 1024 * 1024
  if (n === 0) return '不限'
  return (n / GB).toFixed(1) + ' GB'
}
function fmtTime(s) {
  if (!s) return ''
  const d = new Date(s.replace(' ', 'T'))
  if (isNaN(d)) return s
  const p = (x) => String(x).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}`
}

const loadCapReq = async () => {
  capReqLoading.value = true
  try {
    const { data } = await listPendingCapacityRequests()
    capReqList.value = data || []
  } catch (e) {
    ElMessage.error('加载审批列表失败')
    capReqList.value = []
  } finally {
    capReqLoading.value = false
  }
}
const doApprove = async (r) => {
  if (approveCapSaving.value) return
  approveCapSaving.value = true
  try {
    await approveCapacityRequest(r.id)
    ElMessage.success('已批准并生效：' + r.shareName + ' 扩容至 ' + fmtSize(r.requestedCapacity))
    await loadCapReq()
  } catch (e) {
    ElMessage.error(errMsg(e, '审批失败'))
  } finally {
    approveCapSaving.value = false
  }
}
const openReject = (r) => {
  rejectTarget.value = r
  rejectComment.value = ''
  rejectDialog.value = true
}
const doReject = async () => {
  if (!rejectTarget.value) return
  rejectSaving.value = true
  try {
    await rejectCapacityRequest(rejectTarget.value.id, rejectComment.value.trim())
    ElMessage.success('已驳回')
    rejectDialog.value = false
    await loadCapReq()
  } catch (e) {
    ElMessage.error(errMsg(e, '驳回失败'))
  } finally {
    rejectSaving.value = false
  }
}

onMounted(() => {
  if (auth.hasPerm('SHARE_VIEW')) {
    load()
    if (auth.isAdmin) { loadCapReq(); loadCreateReq() }
  }
})

// 切到审批页签时刷新待审列表
watch(activeTab, (t) => {
  if (t === 'approval') loadCapReq()
  if (t === 'createApproval') loadCreateReq()
  if (t === 'trash') loadTrash()
})

const loadTrash = async () => {
  trashLoading.value = true
  try {
    const { data } = await listShareTrash()
    trash.value = data || []
  } catch (e) {
    ElMessage.error(errMsg(e, '加载回收站失败'))
  } finally {
    trashLoading.value = false
  }
}

const doRestore = async (row) => {
  restoringId.value = row.id
  try {
    await restoreShare(row.id)
    ElMessage.success('已恢复「' + row.name + '」')
    trash.value = trash.value.filter((x) => x.id !== row.id)
    load()   // 恢复后回到空间列表能看到
  } catch (e) {
    ElMessage.error(errMsg(e, '恢复失败'))
  } finally {
    restoringId.value = null
  }
}
</script>

<template>
  <div v-if="auth.hasPerm('SHARE_VIEW')">
    <el-tabs v-model="activeTab" class="doc-tabs">
      <el-tab-pane label="空间列表" name="spaces">
        <div style="margin-bottom:8px;max-width:240px">
          <el-select v-model="spaceType" size="small" @change="load" style="width:100%">
            <el-option label="团队空间" value="TEAM" />
            <el-option label="个人空间" value="PERSONAL" />
            <el-option label="全部" value="" />
          </el-select>
        </div>
        <el-table v-stack-table :data="shares" border stripe v-loading="loading" :empty-text="loading ? '加载中…' : '暂无数据'">
          <el-table-column prop="id" label="ID" width="70"  class-name="stack-hide" />
          <el-table-column label="空间名称" min-width="180">
            <template #default="{ row }">
              <!-- 个人空间默认都叫「我的空间」，并列展示容易被看成重复卡片，这里带上所有者 -->
              {{ row.type === 'PERSONAL' ? (row.ownerName || '未知用户') + ' 的个人空间' : row.name }}
            </template>
          </el-table-column>
          <el-table-column prop="description" label="描述" />
          <el-table-column label="所有者" width="140">
            <template #default="{ row }">{{ row.ownerName || '-' }}</template>
          </el-table-column>
          <el-table-column prop="status" label="状态" width="100">
            <template #default="{ row }">
              <el-tag :type="row.status === 'ACTIVE' ? 'success' : 'info'">{{ row.status === 'ACTIVE' ? '正常' : '归档' }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="类型" width="80">
            <template #default="{ row }">
              <el-tag :type="row.type === 'PERSONAL' ? 'info' : 'success'">{{ row.type === 'PERSONAL' ? '个人' : '团队' }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="容量上限" width="110" class-name="stack-hide">
            <template #default="{ row }">
              <span>{{ row.capacity ? formatGb(row.capacity) : '不限' }}</span>
            </template>
          </el-table-column>
          <el-table-column label="安全属性" min-width="150" class-name="stack-hide">
            <template #default="{ row }">
              <div v-if="spaceSecTags(row).length" class="sec-tags">
                <el-tag v-for="t in spaceSecTags(row)" :key="t" size="small" type="warning" effect="plain">{{ t }}</el-tag>
              </div>
              <span v-else class="hint" style="margin-left:0">未启用</span>
            </template>
          </el-table-column>
          <el-table-column label="创建时间" width="170">
            <!-- 直接 prop 绑定会把后端 ISO 串原样打出来（2026-12-04T09:03:53.123），走 fmtTime 统一格式（N130） -->
            <template #default="{ row }">{{ fmtTime(row.createdAt) }}</template>
          </el-table-column>
          <el-table-column label="操作" width="290" fixed="right">
            <template #default="{ row }">
              <el-button v-if="auth.isAdmin" link type="primary" @click="openSec(row)">安全属性</el-button>
              <el-button v-if="auth.isAdmin" link type="primary" @click="openCap(row)">设容量</el-button>
              <el-button v-if="auth.isAdmin" link type="warning" @click="activeTab = 'approval'">扩容审批</el-button>
              <el-button v-if="auth.hasPerm('SHARE_DELETE')" link type="danger" @click="remove(row)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>
      <el-tab-pane v-if="auth.isAdmin" name="approval">
        <template #label>扩容审批<el-badge v-if="capReqList.length" :value="capReqList.length" :max="99" class="tab-badge" /></template>
        <div v-loading="capReqLoading" class="cap-req-wrap">
          <el-empty v-if="!capReqLoading && !capReqList.length" description="暂无待审批的扩容申请" :image-size="60" />
          <div v-for="r in capReqList" :key="r.id" class="cr-item">
            <div class="cr-head">
              <span class="cr-space">{{ r.shareName || ('空间#' + r.shareId) }}</span>
              <el-tag size="small" type="warning">待审批</el-tag>
            </div>
            <div class="cr-body">
              <div class="cr-line"><span class="cr-k">申请人</span>{{ r.applicantName }}</div>
              <div class="cr-line"><span class="cr-k">当前容量</span>{{ fmtSize(r.currentCapacity) }}</div>
              <div class="cr-line"><span class="cr-k">申请扩容至</span><b>{{ fmtSize(r.requestedCapacity) }}</b></div>
              <div class="cr-line" v-if="r.reason"><span class="cr-k">理由</span>{{ r.reason }}</div>
              <div class="cr-line cr-sub">{{ fmtTime(r.createdAt) }}</div>
            </div>
            <div class="cr-actions">
              <el-button type="success" size="small" :loading="approveCapSaving" @click="doApprove(r)">批准并扩容</el-button>
              <el-button type="danger" size="small" plain @click="openReject(r)">驳回</el-button>
            </div>
          </div>
        </div>
      </el-tab-pane>

      <el-tab-pane v-if="auth.isAdmin" name="createApproval">
        <template #label>创建审批<el-badge v-if="createReqList.length" :value="createReqList.length" :max="99" class="tab-badge" /></template>
        <div v-loading="createReqLoading" class="cap-req-wrap">
          <el-empty v-if="!createReqLoading && !createReqList.length" description="暂无待审批的创建申请" :image-size="60" />
          <div v-for="r in createReqList" :key="r.id" class="cr-item">
            <div class="cr-head">
              <span class="cr-space">{{ r.requestedName || '未命名空间' }}</span>
              <el-tag size="small" type="warning">待审批</el-tag>
            </div>
            <div class="cr-body">
              <div class="cr-line"><span class="cr-k">申请人</span>{{ r.applicantName }}</div>
              <div class="cr-line" v-if="r.requestedDescription"><span class="cr-k">描述</span>{{ r.requestedDescription }}</div>
              <div class="cr-line" v-if="r.requestedColor"><span class="cr-k">主题色</span>{{ r.requestedColor }}</div>
              <div class="cr-line" v-if="r.reason"><span class="cr-k">理由</span>{{ r.reason }}</div>
              <div class="cr-line cr-sub">{{ fmtTime(r.createdAt) }}</div>
            </div>
            <div class="cr-actions">
              <el-button type="success" size="small" :loading="approveCreateSaving" @click="doApproveCreate(r)">批准并创建</el-button>
              <el-button type="danger" size="small" plain @click="openRejectCreate(r)">驳回</el-button>
            </div>
          </div>
        </div>
      </el-tab-pane>

      <el-tab-pane label="回收站" name="trash">
        <p class="hint" style="margin:0 0 10px">
          删除的空间会在这里保留 30 天，期间可随时恢复（文档、版本、权限都还在）；超期由系统自动彻底删除。
        </p>
        <el-table v-loading="trashLoading" :data="trash" border stripe :empty-text="trashLoading ? '加载中…' : '暂无数据'">
          <el-table-column prop="id" label="ID" width="70" />
          <el-table-column prop="name" label="空间名" min-width="180" />
          <el-table-column label="所有者" width="130">
            <template #default="{ row }">{{ row.ownerName || '—' }}</template>
          </el-table-column>
          <el-table-column label="删除时间" width="170">
            <template #default="{ row }">{{ fmtTime(row.deletedAt) }}</template>
          </el-table-column>
          <el-table-column label="操作" width="120" fixed="right">
            <template #default="{ row }">
              <el-button link type="primary" :loading="restoringId === row.id" @click="doRestore(row)">恢复</el-button>
            </template>
          </el-table-column>
          <template #empty>
            <span class="hint">回收站是空的</span>
          </template>
        </el-table>
      </el-tab-pane>
    </el-tabs>

    <el-dialog v-model="secDialog" :title="'空间安全属性 · ' + (secTarget?.name || '')" width="500px">
      <p class="hint" style="margin:0 0 12px">开启后立即对本空间全部现有与新建文档生效，并与单文档安全属性叠加。</p>
      <div class="sec-grid">
        <div class="sec-row" @click="secForm.noCopy = !secForm.noCopy">
          <div><div class="sec-t">空间禁止复制正文</div><div class="sec-d">禁用普通成员阅读时的选中与复制</div></div>
          <el-switch v-model="secForm.noCopy" @click.stop />
        </div>
        <div class="sec-row" @click="secForm.noCapture = !secForm.noCapture">
          <div><div class="sec-t">空间防截屏 / 防录屏</div><div class="sec-d">桌面端与 App 启用系统级防截屏，Web 端开启失焦遮罩与水印</div></div>
          <el-switch v-model="secForm.noCapture" @click.stop />
        </div>
        <div class="sec-row" @click="secForm.watermark = !secForm.watermark">
          <div><div class="sec-t">空间强制个人水印</div><div class="sec-d">所有文档阅读与编辑区平铺当前查看者姓名与时间水印</div></div>
          <el-switch v-model="secForm.watermark" @click.stop />
        </div>
        <div class="sec-row" @click="secForm.noExport = !secForm.noExport">
          <div><div class="sec-t">空间禁止导出与外部打开</div><div class="sec-d">屏蔽普通成员的 Word/Excel/WPS 一键打开及单篇/整库导出</div></div>
          <el-switch v-model="secForm.noExport" @click.stop />
        </div>
      </div>
      <template #footer>
        <el-button @click="secDialog = false">取消</el-button>
        <el-button type="primary" :loading="secSaving" @click="saveSec">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="capDialog" :title="'空间容量 · ' + (capTarget?.name || '')" width="420px">
      <el-form label-width="80px">
        <el-form-item label="当前已用">
          <span>{{ capInfo ? formatGb(capInfo.used) : '—' }}</span>
        </el-form-item>
        <el-form-item label="容量上限">
          <el-input-number v-model="capGb" :min="0" :max="1024" :step="1" :precision="1" style="width: 160px" />
          <span class="hint">GB；0 = 不限（仅受用户总配额约束）。新建团队空间默认 2GB</span>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="capDialog = false">取消</el-button>
        <el-button type="primary" :loading="capSaving" @click="saveCap">保存</el-button>
      </template>
    </el-dialog>

    <!-- 驳回理由 -->
    <el-dialog v-model="rejectDialog" :title="'驳回扩容申请 · ' + (rejectTarget?.shareName || '')" width="420px">
      <el-input v-model="rejectComment" type="textarea" :rows="3" maxlength="200" show-word-limit placeholder="驳回理由（选填）" />
      <template #footer>
        <el-button @click="rejectDialog = false">取消</el-button>
        <el-button type="danger" :loading="rejectSaving" @click="doReject">确认驳回</el-button>
      </template>
    </el-dialog>

    <!-- 驳回创建申请 -->
    <el-dialog v-model="rejectCreate" :title="'驳回创建申请 · ' + (rejectTarget?.requestedName || '')" width="420px">
      <el-input v-model="rejectComment" type="textarea" :rows="3" maxlength="200" show-word-limit placeholder="驳回理由（选填）" />
      <template #footer>
        <el-button @click="rejectCreate = false">取消</el-button>
        <el-button type="danger" :loading="rejectSaving" @click="doRejectCreate">确认驳回</el-button>
      </template>
    </el-dialog>
  </div>
  <el-empty v-else description="无权限访问：需要「共享文档管理（查看）」权限" />
</template>

<style scoped>
.bar { display: flex; align-items: center; margin-bottom: 16px; }
.title { margin: 0; font-size: 18px; color: #0f172a; }
.hint { color: #94a3b8; font-size: 12px; margin-left: 8px; }

/* 扩容审批列表 */
.cr-item { border: 1px solid #eef0f4; border-radius: 8px; padding: 12px 14px; margin-bottom: 12px; }
.cr-head { display: flex; align-items: center; justify-content: space-between; margin-bottom: 8px; }
.cr-space { font-weight: 600; color: #0f172a; font-size: 14px; }
.cr-body { display: flex; flex-wrap: wrap; gap: 4px 22px; }
.cr-line { font-size: 13px; color: #334155; }
.cr-line .cr-k { color: #94a3b8; margin-right: 6px; }
.cr-sub { width: 100%; color: #94a3b8; font-size: 12px; margin-top: 2px; }
.cr-actions { margin-top: 10px; display: flex; gap: 8px; }
html.dark .cr-item { border-color: #2a2a35; }
html.dark .cr-space { color: #e7e7ee; }
html.dark .cr-line { color: #c2c6d2; }

.doc-tabs { margin-bottom: 4px; }
.cap-req-wrap { min-height: 120px; padding: 4px 2px; }
.tab-badge { margin-left: 6px; }
.sec-tags { display: flex; flex-wrap: wrap; gap: 4px; }
.sec-grid { display: flex; flex-direction: column; gap: 10px; }
.sec-row { display: flex; align-items: center; justify-content: space-between; gap: 12px; padding: 10px 12px; border: 1px solid #e5e7eb; border-radius: 8px; cursor: pointer; background: #f8fafc; }
.sec-t { font-size: 13.5px; font-weight: 600; color: #0f172a; }
.sec-d { font-size: 12px; color: #64748b; margin-top: 2px; }
html.dark .sec-row { background: #1e1e2a; border-color: #2f2f40; }
html.dark .sec-t { color: #e7e7ee; }
html.dark .sec-d { color: #9aa0ad; }

/* ===== 响应式（统一断点 1024 / 640，只写布局与尺寸） ===== */
@media (max-width: 1024px) {
  .bar { flex-wrap: wrap; gap: 10px; }
  .cr-item { padding: 12px; }
  .cr-head { flex-wrap: wrap; gap: 6px; }
  .cr-body { gap: 4px 16px; }
  .el-tabs :deep(.el-table) { max-width: 100%; }
}
@media (max-width: 640px) {
  .bar { margin-bottom: 12px; }
  .cr-item { padding: 10px; margin-bottom: 10px; }
  .cr-space { font-size: 13px; overflow: hidden; white-space: nowrap; text-overflow: ellipsis; }
  .cr-body { gap: 4px 12px; }
  .cr-line { font-size: 12px; width: 100%; overflow: hidden; white-space: nowrap; text-overflow: ellipsis; }
  .cr-actions { flex-wrap: wrap; gap: 8px; }
  .cr-actions :deep(.el-button) { flex: 1 1 auto; margin-left: 0; }
  .hint { margin-left: 0; display: block; }
  .el-form :deep(.el-input-number) { width: 100% !important; }
}
</style>
