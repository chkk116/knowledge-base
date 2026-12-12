<template>
  <NodeViewWrapper class="kb-fc-wrap" data-type="flowchart-block">
    <div class="kb-fc" :class="{ editing }">
      <div class="kb-fc-bar">
        <span class="kb-fc-title">
          <svg class="kb-fc-ico" viewBox="0 0 24 24" width="15" height="15" fill="none" aria-hidden="true">
            <rect x="2" y="4" width="8" height="6" rx="1.5" fill="#0ea5e9"/>
            <path d="M10 7h4M14 7l4-3v12l-4-3" stroke="#38bdf8" stroke-width="1.5" fill="none"/>
            <rect x="14" y="10" width="8" height="6" rx="1.5" fill="#7dd3fc"/>
          </svg>
          {{ node.attrs.title || '流程图' }}
        </span>
        <span v-if="lockInfo && !isMine" class="kb-fc-status locked">
          🔒 {{ lockInfo.uname }} 正在编辑 · {{ lockRemainText }}后可接管
        </span>
        <span v-else-if="editing" class="kb-fc-status editing">你正在编辑</span>
        <span class="kb-fc-actions">
          <button class="kb-fc-btn" @click="fit">适应视图</button>
          <button class="kb-fc-btn" title="导出 SVG 矢量图" @click="exportSvg">导出 SVG</button>
          <button class="kb-fc-btn" title="导出 PNG 图片" @click="exportPng">导出 PNG</button>
          <button v-if="!editing && canAcquire" class="kb-fc-btn primary" @click="acquire">编辑</button>
          <button
            v-if="!editing && lockInfo && !isMine"
            class="kb-fc-btn"
            @click="acquire"
          >{{ lockExpired ? '强制接管' : '接管（' + lockRemainText + '）' }}</button>
          <button v-if="editing" class="kb-fc-btn primary" @click="finish">完成编辑</button>
          <button v-if="editing" class="kb-fc-btn" @click="cancel">取消</button>
          <button
            class="kb-fc-btn help"
            :class="{ on: helpOpen }"
            title="使用说明"
            aria-label="使用说明"
            @click="helpOpen = !helpOpen"
          >?</button>
        </span>
      </div>

      <!-- 使用说明：常驻按钮触发，默认收起（不再每次渲染都占一条提示） -->
      <div v-if="helpOpen" class="kb-fc-help" @click.stop>
        <div class="fh-head">
          <span>流程图使用说明</span>
          <button class="fh-close" @click="helpOpen = false">×</button>
        </div>
        <ul>
          <li><b>添加图形</b>：点左侧图形栏的图形，或按住拖到画布指定位置</li>
          <li><b>改文字</b>：双击图形直接输入</li>
          <li><b>连线</b>：从图形右侧 / 底部圆点拖到另一图形的左侧 / 顶部圆点</li>
          <li><b>连线标签</b>：点一下连线，在下方输入「是 / 否」（也可双击标签改）</li>
          <li><b>改样式</b>：选中图形或连线后，右侧属性面板可调填充色 / 边框 / 线宽 / 字号 / 箭头</li>
          <li><b>导出</b>：顶部「导出 SVG / PNG」把当前流程图存成图片</li>
          <li><b>删除</b>：选中图形或连线后按 Delete</li>
        </ul>
      </div>
      <div
        ref="mapEl"
        class="kb-fc-canvas"
        :class="{ readonly: !editing }"
        tabindex="0"
        @mousedown="onMouseDown"
        @keydown="onKeyDown"
        @dragover.prevent
        @drop="onCanvasDrop"
      >
        <!-- 亿图式左侧图形面板：分组 + 真实形状预览，点击添加 / 拖到画布落点 -->
        <!-- @mousedown.stop：面板在画布内，不透传会顺带触发画布的空格点击/拖拽起手 -->
        <div v-if="editing" class="fc-palette" @mousedown.stop>
          <template v-for="g in SHAPE_GROUPS" :key="g.label">
            <div class="fc-pal-group">{{ g.label }}</div>
            <div
              v-for="s in g.items"
              :key="s.key"
              class="fc-pal-item"
              :title="'添加' + s.label + '（可拖到画布指定位置）'"
              draggable="true"
              @click="addShape(s.key)"
              @dragstart="onPaletteDragStart(s.key, $event)"
              @dragend="dragShape = null"
            >
              <svg viewBox="0 0 40 26" width="36" height="24" aria-hidden="true">
                <template v-if="s.key === 'rect'">
                  <rect x="4" y="4" width="32" height="18" rx="3" class="pv-rect" />
                </template>
                <template v-else-if="s.key === 'circle'">
                  <circle cx="20" cy="13" r="10" class="pv-circle" />
                </template>
                <template v-else-if="s.key === 'ellipse'">
                  <ellipse cx="20" cy="13" rx="15" ry="9.5" class="pv-ellipse" />
                </template>
                <template v-else-if="s.key === 'diamond'">
                  <polygon points="20,2.5 37,13 20,23.5 3,13" class="pv-diamond" />
                </template>
                <template v-else-if="s.key === 'document'">
                  <path d="M4 4 h32 v13 c-6 0 -6 5 -11 5 h-10 c-5 0 -5 -5 -11 -5 z" class="pv-document" />
                </template>
                <template v-else-if="s.key === 'step'">
                  <polygon points="10,4 37,4 30,22 3,22" class="pv-step" />
                </template>
                <template v-else-if="s.key === 'data'">
                  <polygon points="10,4 37,4 30,22 3,22" class="pv-data" />
                </template>
                <template v-else-if="s.key === 'database'">
                  <path d="M6 7v12a14 4.5 0 0 0 28 0V7" class="pv-database" />
                  <ellipse cx="20" cy="7" rx="14" ry="4.5" class="pv-database" />
                </template>
                <template v-else-if="s.key === 'preprocess'">
                  <rect x="3" y="5" width="34" height="16" class="pv-preprocess" />
                  <line x1="9" y1="5" x2="9" y2="21" class="pv-preprocess-line" />
                  <line x1="31" y1="5" x2="31" y2="21" class="pv-preprocess-line" />
                </template>
                <template v-else-if="s.key === 'hexagon'">
                  <polygon points="11,4 29,4 37,13 29,22 11,22 3,13" class="pv-hexagon" />
                </template>
                <template v-else-if="s.key === 'manual'">
                  <polygon points="9,4 31,4 37,22 3,22" class="pv-manual" />
                </template>
                <template v-else>
                  <path d="M4 5 h21 a8.5 8.5 0 0 1 0 16 H4 z" class="pv-delay" />
                </template>
              </svg>
              <span class="fc-pal-label">{{ s.label }}</span>
            </div>
          </template>
        </div>
        <VueFlow
          :id="flowId"
          :nodes-draggable="editing"
          :nodes-connectable="editing"
          :elements-selectable="editing"
          :pan-on-drag="true"
          :zoom-on-scroll="true"
          :select-nodes-on-drag="false"
          :delete-key-code="null"
          :selection-key-code="null"
          :multi-selection-key-code="null"
          :pan-activation-key-code="null"
          :min-zoom="0.3"
          :max-zoom="2"
          :default-edge-options="edgeOptions"
          :is-valid-connection="isValidConnection"
          class="fc-flow"
          @node-click="onNodeClick"
          @edge-click="onEdgeClick"
          @pane-click="onPaneClick"
          @node-drag-stop="onDragStop"
          @node-drag-start="onInteractStart"
          @connect-start="onInteractStart"
          @connect-end="onInteractEnd"
          @connect="onConnect"
        >
          <template #node-fcNode="sp">
            <div
              class="fc-node"
              :class="['shape-' + (sp.data?.shape || 'rect'), { editing: editingId === sp.id, selected: selectedId === sp.id }]"
              :style="nodeCssVars(sp.data?.style)"
              @dblclick.stop="startEdit(sp.id)"
            >
              <Handle :id="sp.id + '-t'" type="target" :position="Position.Top" />
              <Handle :id="sp.id + '-l'" type="target" :position="Position.Left" />
              <Handle :id="sp.id + '-b'" type="source" :position="Position.Bottom" />
              <Handle :id="sp.id + '-r'" type="source" :position="Position.Right" />
              <div class="fc-shape" :style="shapeStyle(sp.data?.style)" />
              <div class="fc-body">
                <input
                  v-if="editingId === sp.id"
                  ref="editInput"
                  v-model="editText"
                  class="fc-edit"
                  @keydown="onInputKeyDown"
                  @blur="commitEdit(sp.id)"
                />
                <span v-else class="fc-label">{{ sp.data?.label }}</span>
              </div>
            </div>
          </template>

          <template #edge-fcEdge="esp">
            <BaseEdge
              :id="esp.id"
              :path="bezier(esp).path"
              :marker-end="esp.markerEnd || defaultMarker"
              :style="edgeStyleOf(esp)"
            />
            <EdgeLabelRenderer>
              <div
                class="fc-edge-label"
                :class="{ selected: editing && esp.selected }"
                :style="labelStyle(bezier(esp))"
                @dblclick.stop="startEditEdge(esp.id)"
                @click.stop="onEdgeLabelClick(esp.id)"
              >{{ esp.data?.label || (editing ? '双击加标签' : '') }}</div>
            </EdgeLabelRenderer>
          </template>
        </VueFlow>

        <!-- 右侧属性面板：选中图形/连线后调整外观（对齐设计器属性栏） -->
        <div v-if="editing && (selectedId || selectedEdgeId)" class="fc-inspector" @mousedown.stop @click.stop>
          <div class="fci-head">
            <span>{{ selectedEdgeId ? '连线样式' : '图形样式' }}</span>
            <button class="fci-close" title="关闭" @click="clearSelection">×</button>
          </div>
          <template v-if="selectedEdgeId">
            <label class="fci-row"><span>连线色</span><input type="color" :value="edgeForm.stroke" @input="setEdgeStyle('stroke', $event.target.value)" /></label>
            <label class="fci-row"><span>线宽</span><input type="number" min="0.5" max="8" step="0.5" :value="edgeForm.strokeWidth" @input="setEdgeStyle('strokeWidth', Number($event.target.value))" /></label>
            <label class="fci-row"><span>箭头</span>
              <select :value="edgeForm.arrow" @change="setEdgeArrow($event.target.value)">
                <option value="closed">闭合箭头</option>
                <option value="open">开放箭头</option>
                <option value="none">无箭头</option>
              </select>
            </label>
          </template>
          <template v-else>
            <label class="fci-row"><span>填充色</span><input type="color" :value="nodeForm.fill" @input="setNodeStyle('fill', $event.target.value)" /></label>
            <label class="fci-row"><span>边框色</span><input type="color" :value="nodeForm.stroke" @input="setNodeStyle('stroke', $event.target.value)" /></label>
            <label class="fci-row"><span>边框宽</span><input type="number" min="0.5" max="8" step="0.5" :value="nodeForm.strokeWidth" @input="setNodeStyle('strokeWidth', Number($event.target.value))" /></label>
            <label class="fci-row"><span>文字色</span><input type="color" :value="nodeForm.color" @input="setNodeStyle('color', $event.target.value)" /></label>
            <label class="fci-row"><span>字号</span><input type="number" min="10" max="28" :value="nodeForm.fontSize" @input="setNodeStyle('fontSize', Number($event.target.value))" /></label>
            <button class="kb-fc-btn fci-reset" @click="resetNodeStyle">恢复默认样式</button>
          </template>
        </div>
      </div>

      <!-- 编辑态：上下文操作条 -->
      <div v-if="editing" class="kb-fc-ctx">
        <template v-if="selectedEdgeId">
          <span class="kb-fc-ctx-label">连线标签：</span>
          <input
            ref="edgeLabelInput"
            v-model="edgeLabelEdit"
            class="kb-fc-edge-input"
            placeholder="如 是 / 否"
            @keydown.enter="applyEdgeLabel"
            @blur="applyEdgeLabel"
          />
          <button class="kb-fc-btn" @click="applyEdgeLabel">应用</button>
          <button class="kb-fc-btn danger" @click="deleteEdge(selectedEdgeId)">删除连线</button>
        </template>
        <template v-else-if="selectedId">
          <span class="kb-fc-ctx-label">已选图形：</span>
          <button class="kb-fc-btn danger" @click="deleteNode(selectedId)">删除节点</button>
          <span class="kb-fc-tip">从图形右侧 / 底部圆点拖到另一图形左侧 / 顶部圆点即可连线</span>
        </template>
        <template v-else>
          <span class="kb-fc-tip">从左侧图形栏点选或拖入图形 · 双击图形改文字 · 拖圆点连线</span>
        </template>
      </div>
    </div>
  </NodeViewWrapper>
</template>

<script setup>
import { ref, reactive, computed, watch, onMounted, onBeforeUnmount, nextTick } from 'vue'
import { NodeViewWrapper, nodeViewProps } from '@tiptap/vue-3'
import {
  VueFlow, useVueFlow, MarkerType, Handle, Position,
  BaseEdge, EdgeLabelRenderer, getBezierPath,
} from '@vue-flow/core'
import '@vue-flow/core/dist/style.css'
import '@vue-flow/core/dist/theme-default.css'
import { NodeSelection } from '@tiptap/pm/state'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useAuthStore } from '../../store/auth'

const props = defineProps(nodeViewProps)
const auth = useAuthStore()
const uid = String(auth.user?.id ?? auth.user?.username ?? 'me')
const uname = auth.user?.displayName || auth.user?.username || '我'

const flowId = `fc-${Math.random().toString(36).slice(2, 10)}`
const {
  nodes, edges, addNodes, addEdges, setNodes, setEdges,
  removeNodes, removeEdges, findNode, fitView, screenToFlowCoordinate, updateNodeInternals,
} = useVueFlow(flowId)

const SHAPES = [
  { key: 'rect', label: '矩形' },
  { key: 'circle', label: '圆' },
  { key: 'ellipse', label: '椭圆' },
  { key: 'diamond', label: '菱形' },
  { key: 'document', label: '文档' },
  { key: 'step', label: '步骤' },
]

/* 面板分组（对照 Visio / 亿图的符号库思路：按用途分组，而不是一屏平铺）
 *  - 常用：ISO 5807 基本流程图符号
 *  - 数据 / 流程：数据输入输出、存储（数据库圆柱）、子流程、准备、手动操作、延迟
 *  以后要 BPMN / 泳道 / ER 专用符号，再按同样方式加组即可 */
const SHAPE_GROUPS = [
  { label: '常用', items: SHAPES },
  { label: '数据 · 流程', items: [
    { key: 'data', label: '数据' },
    { key: 'database', label: '数据库' },
    { key: 'preprocess', label: '子流程' },
    { key: 'hexagon', label: '准备' },
    { key: 'manual', label: '手动' },
    { key: 'delay', label: '延迟' },
  ]},
]

const mapEl = ref(null)
// 操作说明默认收起：按钮常驻在工具栏，用户想看再点，不再每次渲染都弹一条引导条
const helpOpen = ref(false)
const editInput = ref(null)
const edgeLabelInput = ref(null)
const editing = ref(false)
const selectedId = ref(null)
const selectedEdgeId = ref(null)
const editingId = ref(null)
const editText = ref('')
const edgeLabelEdit = ref('')
const dirty = ref(false)
let snapshot = ''
let idc = 0
let edgec = 0

const LOCK_TIMEOUT = 120000

const edgeOptions = {
  type: 'fcEdge',
  style: { stroke: '#94a3b8', strokeWidth: 1.5 },
  markerEnd: { type: MarkerType.ArrowClosed, color: '#94a3b8' },
}
const edgeStyle = { stroke: '#94a3b8', strokeWidth: 1.5 }

// ---------- 属性面板：图形 / 连线的外观（选中后右侧浮层调整，样式写进 data 持久化） ----------
const defaultMarker = edgeOptions.markerEnd
const nodeForm = reactive({ fill: '#dbeafe', stroke: '#3b82f6', strokeWidth: 1.5, color: '#1e3a8a', fontSize: 13 })
const edgeForm = reactive({ stroke: '#94a3b8', strokeWidth: 1.5, arrow: 'closed' })

function nodeCssVars(s) {
  const o = {}
  if (s?.fill) o['--fc-fill'] = s.fill          // clip 形状内层 ::before 用
  if (s?.color) o.color = s.color
  if (s?.fontSize) o.fontSize = s.fontSize + 'px'
  return o
}
function shapeStyle(s) {
  const o = {}
  if (s?.fill) o.background = s.fill
  if (s?.stroke) { o.borderColor = s.stroke; o.borderStyle = 'solid' }
  if (s?.strokeWidth) o.borderWidth = s.strokeWidth + 'px'
  return o
}
function edgeStyleOf(esp) {
  const st = esp?.style || edgeStyle
  return { stroke: st.stroke || edgeStyle.stroke, strokeWidth: st.strokeWidth ?? edgeStyle.strokeWidth }
}
function currentNode() { return selectedId.value ? findNode(selectedId.value) : null }
function currentEdge() { return selectedEdgeId.value ? edges.value.find((e) => e.id === selectedEdgeId.value) : null }
function syncForms() {
  const n = currentNode()
  if (n) {
    const s = n.data?.style || {}
    nodeForm.fill = s.fill || '#dbeafe'
    nodeForm.stroke = s.stroke || '#3b82f6'
    nodeForm.strokeWidth = s.strokeWidth ?? 1.5
    nodeForm.color = s.color || '#1e3a8a'
    nodeForm.fontSize = s.fontSize ?? 13
  }
  const e = currentEdge()
  if (e) {
    const st = e.style || edgeStyle
    edgeForm.stroke = st.stroke || edgeStyle.stroke
    edgeForm.strokeWidth = st.strokeWidth ?? edgeStyle.strokeWidth
    edgeForm.arrow = e.markerEnd === null ? 'none'
      : (e.markerEnd?.type === MarkerType.ArrowOpen ? 'open' : 'closed')
  }
}
watch([selectedId, selectedEdgeId, editing], syncForms)

// 属性面板输入校验：即便有人绕过 UI（控制台改 DOM / 直接改持久化数据），也不让非法值进 style
// 只认合法的 CSS hex 长度：3 / 4 / 6 / 8 位（{3,8} 会放过 #12345、#1234567 这类非法值）；
// 返回 String(v)：校验的是 String(v)，存的也必须是同一个字符串，否则
// 「对象的 toString 返回合法 hex」这类值会绕过校验、以原对象形态进持久化
function safeColor(v) { const s = String(v); return /^#(?:[0-9a-fA-F]{3,4}|[0-9a-fA-F]{6}|[0-9a-fA-F]{8})$/.test(s) ? s : null }
function safeNum(v, min, max) {
  const n = Number(v)
  return Number.isFinite(n) && n >= min && n <= max ? n : null
}
function validateStyleValue(key, val) {
  if (['fill', 'stroke', 'color'].includes(key)) return safeColor(val)
  if (key === 'strokeWidth') return safeNum(val, 0.5, 8)
  if (key === 'fontSize') return safeNum(val, 10, 28)
  return null
}
function setNodeStyle(key, val) {
  const id = selectedId.value
  const safe = validateStyleValue(key, val)
  if (!id || safe === null) return
  setNodes(nodes.value.map((n) => n.id === id
    ? { ...n, data: { ...n.data, style: { ...(n.data?.style || {}), [key]: safe } } }
    : n))
  nodeForm[key] = safe
  dirty.value = true
}
function resetNodeStyle() {
  const id = selectedId.value
  if (!id) return
  setNodes(nodes.value.map((n) => n.id === id ? { ...n, data: { ...n.data, style: {} } } : n))
  Object.assign(nodeForm, { fill: '#dbeafe', stroke: '#3b82f6', strokeWidth: 1.5, color: '#1e3a8a', fontSize: 13 })
  dirty.value = true
}
function setEdgeStyle(key, val) {
  const id = selectedEdgeId.value
  const safe = validateStyleValue(key, val)
  if (!id || safe === null) return
  setEdges(edges.value.map((e) => e.id === id
    ? { ...e, style: { ...(e.style || { ...edgeStyle }), [key]: safe } }
    : e))
  edgeForm[key] = safe
  dirty.value = true
}
function setEdgeArrow(v) {
  const id = selectedEdgeId.value
  if (!id) return
  const markerEnd = v === 'none' ? null
    : { type: v === 'open' ? MarkerType.ArrowOpen : MarkerType.ArrowClosed, color: edgeForm.stroke }
  setEdges(edges.value.map((e) => e.id === id ? { ...e, markerEnd } : e))
  edgeForm.arrow = v
  dirty.value = true
}
function clearSelection() { selectedId.value = null; selectedEdgeId.value = null }

// ---------- 导出：零依赖 SVG 生成 + SVG→PNG（不引入 html-to-image 之类大包） ----------
function buildSvg() {
  const ns = nodes.value, es = edges.value
  if (!ns.length) { ElMessage.warning('画布为空，无法导出'); return null }
  const sizeOf = (n) => {
    const sh = n.data?.shape || 'rect'
    if (sh === 'circle') return { w: 72, h: 72 }
    if (sh === 'diamond') return { w: 110, h: 70 }
    if (['database', 'preprocess', 'hexagon', 'manual', 'delay', 'document', 'data', 'step'].includes(sh)) return { w: 120, h: 56 }
    return { w: 110, h: 46 }
  }
  let minX = Infinity, minY = Infinity, maxX = -Infinity, maxY = -Infinity
  ns.forEach((n) => {
    const { w, h } = sizeOf(n)
    minX = Math.min(minX, n.position.x); minY = Math.min(minY, n.position.y)
    maxX = Math.max(maxX, n.position.x + w); maxY = Math.max(maxY, n.position.y + h)
  })
  const pad = 40, W = Math.ceil(maxX - minX + pad * 2), H = Math.ceil(maxY - minY + pad * 2)
  const X = (v) => Math.round(v - minX + pad), Y = (v) => Math.round(v - minY + pad)
  const esc = (t) => String(t ?? '').replace(/[&<>"']/g, (c) =>
    ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&apos;' }[c]))
  const p = [`<svg xmlns="http://www.w3.org/2000/svg" width="${W}" height="${H}" viewBox="0 0 ${W} ${H}">`,
    `<rect width="100%" height="100%" fill="#ffffff"/>`,
    `<defs><marker id="fc-arr" markerWidth="10" markerHeight="8" refX="9" refY="4" orient="auto"><path d="M0,0 L10,4 L0,8 z" fill="#64748b"/></marker></defs>`]
  es.forEach((e) => {
    const a = ns.find((n) => n.id === e.source), b = ns.find((n) => n.id === e.target)
    if (!a || !b) return
    const sa = sizeOf(a), sb = sizeOf(b)
    const x1 = X(a.position.x + sa.w / 2), y1 = Y(a.position.y + sa.h / 2)
    const x2 = X(b.position.x + sb.w / 2), y2 = Y(b.position.y + sb.h / 2)
    const st = e.style || edgeStyle
    const color = st.stroke || edgeStyle.stroke, wd = st.strokeWidth ?? 1.5
    const noArrow = e.markerEnd === null
    p.push(`<path d="M${x1},${y1} C${x1},${Math.round((y1 + y2) / 2)} ${x2},${Math.round((y1 + y2) / 2)} ${x2},${y2}" fill="none" stroke="${esc(color)}" stroke-width="${wd}"${noArrow ? '' : ' marker-end="url(#fc-arr)"'}/>`)
    const lab = e.data?.label
    if (lab) {
      const mx = Math.round((x1 + x2) / 2), my = Math.round((y1 + y2) / 2)
      p.push(`<rect x="${mx - 30}" y="${my - 11}" width="60" height="20" rx="6" fill="#fff" stroke="#e2e8f0"/>`)
      p.push(`<text x="${mx}" y="${my + 3}" text-anchor="middle" font-size="12" fill="#475569">${esc(lab)}</text>`)
    }
  })
  ns.forEach((n) => {
    const { w, h } = sizeOf(n), x = X(n.position.x), y = Y(n.position.y)
    const sh = n.data?.shape || 'rect', st = n.data?.style || {}
    const fill = st.fill || '#e8f1ff', stroke = st.stroke || '#3b82f6'
    const sw = st.strokeWidth ?? 1.5, color = st.color || '#1e293b', fs = st.fontSize || 13
    const cx = x + w / 2, cy = y + h / 2
    if (sh === 'circle' || sh === 'ellipse') {
      p.push(`<ellipse cx="${cx}" cy="${cy}" rx="${w / 2}" ry="${h / 2}" fill="${esc(fill)}" stroke="${esc(stroke)}" stroke-width="${sw}"/>`)
    } else if (sh === 'diamond') {
      p.push(`<polygon points="${cx},${y} ${x + w},${cy} ${cx},${y + h} ${x},${cy}" fill="${esc(fill)}" stroke="${esc(stroke)}" stroke-width="${sw}"/>`)
    } else {
      p.push(`<rect x="${x}" y="${y}" width="${w}" height="${h}" rx="${sh === 'delay' ? 18 : 4}" fill="${esc(fill)}" stroke="${esc(stroke)}" stroke-width="${sw}"/>`)
    }
    p.push(`<text x="${cx}" y="${cy + fs / 3}" text-anchor="middle" font-size="${fs}" font-weight="600" fill="${esc(color)}">${esc(n.data?.label || '')}</text>`)
  })
  p.push('</svg>')
  return { svg: p.join(''), w: W, h: H }
}
function downloadBlob(blob, name) {
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url; a.download = name
  document.body.appendChild(a); a.click(); a.remove()
  setTimeout(() => URL.revokeObjectURL(url), 1000)
}
function exportSvg() {
  const out = buildSvg()
  if (!out) return
  downloadBlob(new Blob([out.svg], { type: 'image/svg+xml;charset=utf-8' }), 'flowchart.svg')
  ElMessage.success('已导出 SVG')
}
function exportPng() {
  const out = buildSvg()
  if (!out) return
  const url = URL.createObjectURL(new Blob([out.svg], { type: 'image/svg+xml;charset=utf-8' }))
  const img = new Image()
  img.onload = () => {
    const c = document.createElement('canvas')
    c.width = out.w * 2; c.height = out.h * 2
    const ctx = c.getContext('2d')
    ctx.scale(2, 2); ctx.drawImage(img, 0, 0)
    c.toBlob((b) => { if (b) { downloadBlob(b, 'flowchart.png'); ElMessage.success('已导出 PNG') } }, 'image/png')
    URL.revokeObjectURL(url)
  }
  img.onerror = () => { ElMessage.error('导出失败'); URL.revokeObjectURL(url) }
  img.src = url
}

// ---------- 锁状态 ----------
const lockInfo = computed(() => {
  try {
    return props.node.attrs.locked ? JSON.parse(props.node.attrs.locked) : null
  } catch {
    return null
  }
})
const isMine = computed(() => !!lockInfo.value && String(lockInfo.value.uid) === uid)
const lockExpired = computed(
  () => !!lockInfo.value && Date.now() - Number(lockInfo.value.ts) > LOCK_TIMEOUT
)

// 锁剩余时间倒计时（每秒 tick；持有者心跳刷新 ts，倒计时随之重置）
const nowTick = ref(Date.now())
let tickTimer = null
const lockRemainSec = computed(() => {
  const li = lockInfo.value
  if (!li) return 0
  return Math.max(0, Math.ceil((LOCK_TIMEOUT - (nowTick.value - Number(li.ts))) / 1000))
})
const lockRemainText = computed(() => {
  const sec = lockRemainSec.value
  if (sec <= 0) return '可接管'
  const m = Math.floor(sec / 60), ss = sec % 60
  return (m > 0 ? m + '分' : '') + ss + '秒'
})
const canAcquire = computed(() => props.editor.isEditable && !editing.value &&
  (!lockInfo.value || isMine.value || lockExpired.value))

// 锁心跳：编辑中每 60s 续一次 locked.ts，避免 2 分钟超时把编辑态踢出（与表格块同一实现）
let lockHeartbeat = null
function startHeartbeat() {
  stopHeartbeat()
  lockHeartbeat = setInterval(() => {
    if (!editing.value) return stopHeartbeat()
    try {
      props.updateAttributes({ locked: JSON.stringify({ uid, uname, ts: Date.now() }) })
    } catch { /* ignore */ }
  }, 60000)
}
function stopHeartbeat() {
  if (lockHeartbeat) { clearInterval(lockHeartbeat); lockHeartbeat = null }
}

// ---------- 数据解析 / 序列化 ----------
function parseData() {
  let raw = null
  try {
    raw = props.node.attrs.data ? JSON.parse(props.node.attrs.data) : null
  } catch {
    raw = null
  }
  if (raw && Array.isArray(raw.nodes)) {
    const ns = raw.nodes.map((n) => ({
      id: n.id,
      type: 'fcNode',
      position: { x: n.position?.x ?? 0, y: n.position?.y ?? 0 },
      data: { label: n.data?.label ?? '', shape: n.data?.shape || 'rect', style: n.data?.style || {} },
    }))
    const es = (raw.edges || []).map((e) => ({
      id: e.id,
      source: e.source,
      target: e.target,
      sourceHandle: e.sourceHandle ?? `${e.source}-b`,
      targetHandle: e.targetHandle ?? `${e.target}-t`,
      type: 'fcEdge',
      data: { label: e.data?.label ?? '' },
      ...(e.style ? { style: e.style } : {}),
      ...(e.markerEnd ? { markerEnd: e.markerEnd } : {}),
    }))
    return { nodes: ns, edges: es }
  }
  // 预置：一个「开始」矩形节点
  return {
    nodes: [{ id: 'n1', type: 'fcNode', position: { x: 120, y: 120 }, data: { label: '开始', shape: 'rect' } }],
    edges: [],
  }
}

function serialize() {
  const ns = nodes.value.map((n) => ({
    id: n.id,
    type: 'fcNode',
    position: { x: Math.round(n.position.x), y: Math.round(n.position.y) },
    data: { label: n.data?.label ?? '', shape: n.data?.shape || 'rect', style: n.data?.style || {} },
  }))
  const es = edges.value.map((e) => ({
    id: e.id,
    source: e.source,
    target: e.target,
    sourceHandle: e.sourceHandle,
    targetHandle: e.targetHandle,
    type: 'fcEdge',
    data: { label: e.data?.label ?? '' },
    ...(e.style ? { style: e.style } : {}),
    ...(e.markerEnd ? { markerEnd: e.markerEnd } : {}),
  }))
  return { nodes: ns, edges: es }
}

function maxIdc(ns) {
  let m = 0
  ns.forEach((n) => {
    const mm = /n(\d+)/.exec(n.id)
    if (mm) m = Math.max(m, +mm[1])
  })
  return m
}
function maxEdgec(es) {
  let m = 0
  es.forEach((e) => {
    const mm = /e(\d+)/.exec(e.id)
    if (mm) m = Math.max(m, +mm[1])
  })
  return m
}

// ---------- 渲染 / 加载 ----------
function loadFromProps() {
  const parsed = parseData()
  idc = maxIdc(parsed.nodes)
  edgec = maxEdgec(parsed.edges)
  setNodes(parsed.nodes)
  setEdges(parsed.edges)
  selectedId.value = parsed.nodes.length ? parsed.nodes[0].id : null
  selectedEdgeId.value = null
}

// 交互期标记（N47）
// 视图重居中会改画布变换矩阵。若此刻用户正按住鼠标拖连线或拖节点，画布会在指针底下
// 移动，落点按新变换算、起点还是旧变换下的 handle —— 表现就是「拖到节点上也连不上，
// 松开后什么都没有」。三档延时 fit 本来是等节点尺寸测量完成，但必须让位于交互。
let interacting = false
const onInteractStart = () => { interacting = true }
const onInteractEnd = () => { interacting = false }

function fit() {
  ;[0, 200, 500].forEach((delay) => {
    setTimeout(() => {
      if (interacting) return
      Promise.resolve(fitView({ padding: 0.2, duration: 0 }))
        // 变换变了，handle 的绝对坐标也要重算，否则命中判定还停在旧位置
        .then(() => updateNodeInternals())
        .catch(() => {})
    }, delay)
  })
}

// 计算贝塞尔路径与标签位置（连线 slot 用）
function bezier(esp) {
  const [path, labelX, labelY] = getBezierPath({
    sourceX: esp.sourceX,
    sourceY: esp.sourceY,
    sourcePosition: esp.sourcePosition,
    targetX: esp.targetX,
    targetY: esp.targetY,
    targetPosition: esp.targetPosition,
  })
  return { path, x: labelX, y: labelY }
}
function labelStyle(b) {
  return {
    position: 'absolute',
    transform: `translate(-50%, -50%) translate(${b.x}px, ${b.y}px)`,
    pointerEvents: 'all',
  }
}

// ---------- 形状 / 连线操作 ----------
/**
 * addShape(shape, pos?)
 *  - pos 不传：点击面板添加，落在当前最右侧节点右边 200px（避免与已有图形重叠）
 *  - pos 传（拖拽落点）：按落点放置，不触发适应视图（拖拽时视图跳动很突兀）
 */
function addShape(shape, pos) {
  const nid = 'n' + (++idc)
  let position
  if (pos) {
    position = { x: pos.x - 40, y: pos.y - 20 }   // 让图形中心大致落在指针处
  } else {
    let maxX = 0
    let maxY = 0
    nodes.value.forEach((n) => {
      maxX = Math.max(maxX, n.position.x)
      maxY = Math.max(maxY, n.position.y)
    })
    position = nodes.value.length ? { x: maxX + 200, y: maxY } : { x: 120, y: 120 }
  }
  addNodes({
    id: nid,
    type: 'fcNode',
    position,
    data: { label: '节点', shape },
  })
  selectedId.value = nid
  selectedEdgeId.value = null
  dirty.value = true
  if (!pos) { fit(); startEdit(nid) }
}

// 拖拽放置（亿图式：从左侧图形面板拖到画布落点）
let dragShape = null
const onPaletteDragStart = (shape, e) => {
  dragShape = shape
  e.dataTransfer.effectAllowed = 'copy'
  e.dataTransfer.setData('text/plain', shape)   // Firefox 需要 setData 才会触发 drag 事件
}
const onCanvasDrop = (e) => {
  if (!dragShape || !editing.value) return
  e.preventDefault()
  const p = screenToFlowCoordinate({ x: e.clientX, y: e.clientY })
  addShape(dragShape, p)
  dragShape = null
}

// 连线：从源 handle 拖到目标 handle
function onConnect(c) {
  if (c.source === c.target) return
  const eid = 'e' + (++edgec)
  addEdges({
    id: eid,
    source: c.source,
    target: c.target,
    sourceHandle: c.sourceHandle,
    targetHandle: c.targetHandle,
    type: 'fcEdge',
    data: { label: '' },
  })
  selectedEdgeId.value = eid
  selectedId.value = null
  edgeLabelEdit.value = ''
  dirty.value = true
  nextTick(() => edgeLabelInput.value?.focus())
}
function isValidConnection(c) {
  return c.source !== c.target
}

function deleteNode(id) {
  if (!id) return
  removeNodes(id, true)   // 连带删除相连连线
  selectedId.value = nodes.value.length ? nodes.value[0].id : null
  dirty.value = true
  fit()
}
function deleteEdge(id) {
  if (!id) return
  removeEdges(id)
  selectedEdgeId.value = null
  dirty.value = true
}

// 连线标签
function onEdgeClick({ edge }) {
  if (!editing.value) return
  selectedEdgeId.value = edge.id
  selectedId.value = null
  edgeLabelEdit.value = edge.data?.label ?? ''
  nextTick(() => edgeLabelInput.value?.focus())
}
function onEdgeLabelClick(id) {
  if (!editing.value) return
  selectedEdgeId.value = id
  selectedId.value = null
  const e = edges.value.find((x) => x.id === id)
  edgeLabelEdit.value = e?.data?.label ?? ''
  nextTick(() => edgeLabelInput.value?.focus())
}
function startEditEdge(id) {
  onEdgeLabelClick(id)
}
function applyEdgeLabel() {
  if (!selectedEdgeId.value) return
  const id = selectedEdgeId.value
  const val = edgeLabelEdit.value.trim()
  setEdges(edges.value.map((e) =>
    e.id === id ? { ...e, data: { ...(e.data || {}), label: val } } : e
  ))
  dirty.value = true
}

// ---------- 文字编辑 ----------
function startEdit(id) {
  if (!id) return
  const node = findNode(id)
  if (!node) return
  editingId.value = id
  editText.value = node.data?.label ?? ''
  selectedId.value = id
  selectedEdgeId.value = null
  nextTick(() => {
    editInput.value?.focus()
    editInput.value?.select()
  })
}
function commitEdit(id) {
  if (!id || editingId.value !== id) return
  const node = findNode(id)
  if (node) node.data.label = editText.value.trim() || '未命名'
  editingId.value = null
  dirty.value = true
}
function cancelEdit() {
  editingId.value = null
}
function onInputKeyDown(e) {
  e.stopPropagation()
  if (e.key === 'Enter' || e.key === 'Tab') {
    e.preventDefault()
    commitEdit(editingId.value)
  } else if (e.key === 'Escape') {
    e.preventDefault()
    cancelEdit()
  }
}

// ---------- 事件拦截 ----------
function onMouseDown(e) {
  e.stopPropagation()
  const active = document.activeElement
  if (active && active !== document.body && active.closest?.('.ProseMirror')) {
    try { active.blur() } catch { /* ignore */ }
  }
  if (editing.value) mapEl.value?.focus({ preventScroll: true })
}
function onKeyDown(e) {
  if (editingId.value) return
  if (!editing.value) return
  const k = e.key
  if (k !== 'Tab' && k !== 'Enter' && k !== 'F2' && k !== 'Delete' && k !== 'Backspace') return
  e.stopPropagation()
  e.preventDefault()
  if (k === 'Enter' || k === 'F2') {
    if (selectedId.value) startEdit(selectedId.value)
    else if (selectedEdgeId.value) startEditEdge(selectedEdgeId.value)
  } else if (k === 'Delete' || k === 'Backspace') {
    if (selectedEdgeId.value) deleteEdge(selectedEdgeId.value)
    else if (selectedId.value) deleteNode(selectedId.value)
  }
}

function onNodeClick({ node }) {
  if (!editing.value) return
  selectedId.value = node.id
  selectedEdgeId.value = null
  mapEl.value?.focus({ preventScroll: true })
}
function onPaneClick() {
  if (!editing.value) return
  selectedId.value = null
  selectedEdgeId.value = null
}
function onDragStop() {
  interacting = false
  if (editing.value) dirty.value = true
}

// ---------- 编辑锁生命周期 ----------
function acquire() {
  if (lockInfo.value && !isMine.value && !lockExpired.value) {
    ElMessage.warning('「' + lockInfo.value.uname + '」正在编辑，约 ' + lockRemainText.value + ' 后可接管（对方关闭页面或掉线会提前释放）')
    return
  }
  snapshot = JSON.stringify(serialize())
  editing.value = true
  startHeartbeat()
  selectedId.value = nodes.value.length ? nodes.value[0].id : null
  selectedEdgeId.value = null
  props.updateAttributes({
    locked: JSON.stringify({ uid, uname, ts: Date.now() }),
  })
  fit()
}
async function finish() {
  // 保存前先看锁还是不是我的（N55）：data 是节点属性，Yjs 整块 LWW，
  // 锁被他人接管后直接写会静默覆盖对方刚保存的流程图。
  const holder = lockInfo.value
  // 与 isMine 同一套归一化比较：锁里的 uid 可能是数字（历史数据/其他写入方），
  // 直接 !== 会让「保存自己的改动」也弹保存冲突
  const holderMine = !!holder && String(holder.uid) === uid
  if (holder && !holderMine && !lockExpired.value && dirty.value) {
    try {
      await ElMessageBox.confirm(
        '「' + holder.uname + '」已接管这份流程图的编辑。继续保存会用你这边的内容覆盖对方刚保存的版本。',
        '保存冲突',
        { confirmButtonText: '仍然保存', cancelButtonText: '放弃我的改动', type: 'warning' },
      )
    } catch {
      editing.value = false
      stopHeartbeat()
      editingId.value = null
      selectedId.value = null
      selectedEdgeId.value = null
      dirty.value = false
      loadFromProps()
      return
    }
  }
  if (dirty.value) {
    props.updateAttributes({
      data: JSON.stringify(serialize()),
      locked: '',
    })
  } else {
    props.updateAttributes({ locked: '' })
  }
  editing.value = false
  stopHeartbeat()
  editingId.value = null
  selectedId.value = null
  selectedEdgeId.value = null
  dirty.value = false
}
function cancel() {
  loadFromProps()
  fit()
  editing.value = false
  stopHeartbeat()
  editingId.value = null
  selectedId.value = null
  selectedEdgeId.value = null
  dirty.value = false
}

watch(
  [() => props.node.attrs.data, () => props.node.attrs.locked, editing],
  () => {
    if (editing.value) return
    nextTick(() => loadFromProps())
  },
  { immediate: false }
)

// 只读态键盘保护：焦点在 PM 且 NodeSelection 选中本块时，打字会删块——拦截
const guardKey = (e) => {
  if (editing.value) return   // 编辑态由容器拦截逻辑处理
  const ae = document.activeElement
  if (!ae || !ae.closest || !ae.closest('.ProseMirror')) return
  try {
    const sel = props.editor.state.selection
    if (sel instanceof NodeSelection && sel.node.type.name === 'flowchartBlock') {
      e.stopImmediatePropagation()
      e.preventDefault()
    }
  } catch { /* ignore */ }
}

// 把编辑中数据从引擎内存落回节点属性（『转为普通文档』前由编辑器派发事件触发，
// 防转换时拿到空 data 导致表格/图块内容丢失）
function flushData() {
  if (editing.value && dirty.value) {
    try { props.updateAttributes({ data: JSON.stringify(serialize()) }) } catch { /* ignore */ }
  }
}

onMounted(() => {
  tickTimer = setInterval(() => { nowTick.value = Date.now() }, 1000)
  document.addEventListener('keydown', guardKey, true)
  nextTick(() => {
    loadFromProps()
    fit()
  })
  window.addEventListener('kb:flush-diagram', flushData)
})
onBeforeUnmount(() => {
  clearInterval(tickTimer)
  window.removeEventListener('kb:flush-diagram', flushData)
  stopHeartbeat()
  document.removeEventListener('keydown', guardKey, true)
  if (editing.value && dirty.value) {
    try {
      props.updateAttributes({ data: JSON.stringify(serialize()), locked: '' })
    } catch { /* 卸载晚期属性更新可能失败，锁会随超时自动释放 */ }
  }
  editing.value = false
  stopHeartbeat()
})
</script>

<style>
/* 右侧属性面板：浮动在画布内，编辑态选中图形/连线时出现 */
.fc-inspector {
  position: absolute; right: 10px; top: 10px; z-index: 20; width: 210px;
  background: #fff; border: 1px solid #e2e8f0; border-radius: 10px;
  box-shadow: 0 8px 24px rgba(15,23,42,.14); padding: 10px 12px;
  font-size: 12px; color: #334155;
}
.fci-head { display: flex; align-items: center; justify-content: space-between; font-weight: 700; margin-bottom: 8px; }
.fci-close { border: 0; background: transparent; font-size: 16px; line-height: 1; cursor: pointer; color: #94a3b8; }
.fci-row { display: flex; align-items: center; justify-content: space-between; gap: 8px; margin: 6px 0; }
.fci-row input[type="color"] { width: 44px; height: 24px; padding: 1px; border: 1px solid #e2e8f0; border-radius: 4px; background: #fff; cursor: pointer; }
.fci-row input[type="number"], .fci-row select { width: 92px; padding: 3px 6px; font-size: 12px; background: #fff; color: #334155; border: 1px solid #e2e8f0; border-radius: 5px; }
.fci-reset { width: 100%; margin-top: 8px; }
html.dark .fc-inspector { background: #1f2130; border-color: #34345a; color: #d5d6e4; box-shadow: 0 8px 24px rgba(0,0,0,.4); }
html.dark .fci-row input[type="number"], html.dark .fci-row select { background: #26283a; border-color: #3b3d5c; color: #e2e8f0; }
html.dark .fci-row input[type="color"] { background: #26283a; border-color: #3b3d5c; }
.kb-fc-wrap { margin: 10px 0; }
.kb-fc {
  border: 1px solid var(--border, #e5e7eb);
  border-radius: 10px;
  overflow: hidden;
  background: #fff;
  position: relative;
}
.kb-fc.editing { border-color: var(--el-color-primary); }
.kb-fc-bar {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 7px 12px;
  background: #f8fafc;
  border-bottom: 1px solid var(--border, #e5e7eb);
  font-size: 13px;
  flex-wrap: wrap;
}
.kb-fc-title { font-weight: 600; color: #334155; display: inline-flex; align-items: center; gap: 6px; }
.kb-fc-ico { flex: none; }
.kb-fc-status { font-size: 12px; }
.kb-fc-status.locked { color: #d97706; }
.kb-fc-status.editing { color: var(--el-color-primary); }
.kb-fc-actions { margin-left: auto; display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.kb-fc-btn {
  border: 1px solid var(--border, #e5e7eb);
  background: #fff;
  color: #475569;
  border-radius: 6px;
  padding: 3px 10px;
  font-size: 12px;
  cursor: pointer;
}
.kb-fc-btn.primary { background: var(--el-color-primary); border-color: var(--el-color-primary); color: #fff; }
.kb-fc-btn.danger { background: #fff; border-color: #fca5a5; color: #dc2626; }
.kb-fc-btn:hover { opacity: 0.88; }
.kb-fc-btn.help {
  width: 24px; height: 24px; padding: 0; border-radius: 50%;
  font-weight: 700; color: #64748b; line-height: 1;
}
.kb-fc-btn.help.on { background: #e0f2fe; border-color: #7dd3fc; color: #0284c7; }
/* 使用说明面板（按钮触发，默认收起）。
   原来也在右上角，关闭用的 × 正好被 210px 宽的属性面板压住，点不到（N48）。
   改走中上位置：左右两侧分别被图形栏和属性面板占着，中间是空的。 */
.kb-fc-help {
  /* z-index 必须高于右侧属性面板（.fc-inspector，z-index 20）：面板 210px 宽，
     窄屏（正文列 ≤ 820px）时仍会压到居中的这块，× 就又点不到了（N48 复发）。 */
  position: absolute; left: 50%; transform: translateX(-50%); top: 42px; z-index: 21;
  width: 320px; max-width: calc(100% - 20px);
  background: #fff; border: 1px solid #e2e8f0; border-radius: 10px;
  box-shadow: 0 8px 22px rgba(15, 23, 42, .12);
  padding: 10px 12px 8px;
  font-size: 12px; color: #475569;
}
html.dark .kb-fc-help { background: #1b1b24; border-color: #2a2a35; color: #c7cad4; }
.fh-head {
  display: flex; align-items: center; justify-content: space-between;
  font-weight: 600; color: #334155; margin-bottom: 6px;
}
html.dark .fh-head { color: #e7e7ee; }
.fh-close {
  border: none; background: transparent; cursor: pointer;
  font-size: 16px; line-height: 1; color: #94a3b8;
}
.fh-close:hover { color: #475569; }
.kb-fc-help ul { margin: 0; padding-left: 16px; }
.kb-fc-help li { line-height: 1.9; }
.kb-fc-help b { color: #0f172a; font-weight: 600; }
html.dark .kb-fc-help b { color: #f1f5f9; }
.kb-fc-canvas { height: 420px; position: relative; outline: none; }
.kb-fc-canvas.readonly { background:
  radial-gradient(circle, #eef2f7 1px, transparent 1px) 0 0 / 22px 22px; }
.kb-fc-ctx {
  padding: 5px 12px;
  font-size: 12px;
  color: #94a3b8;
  background: #fafbfc;
  border-top: 1px dashed var(--border, #e5e7eb);
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.kb-fc-ctx-label { color: #475569; }
.kb-fc-tip { color: #94a3b8; }
.kb-fc-edge-input {
  border: 1px solid var(--border, #e5e7eb);
  border-radius: 5px;
  padding: 3px 8px;
  font-size: 12px;
  width: 140px;
  outline: none;
}
.kb-fc-edge-input:focus { border-color: var(--el-color-primary); }
.fc-flow { width: 100%; height: 100%; background: transparent; }

/* 节点外观（对照亿图：浅色填充 + 深色描边 + 深色文字） */
.fc-node {
  position: relative;
  display: flex;
  align-items: center;
  justify-content: center;
  min-width: 64px;
  min-height: 40px;
  color: #1e3a8a;
  font-size: 13px;
  font-weight: 600;
  cursor: grab;
  user-select: none;
}
.kb-fc.editing .fc-node { cursor: grab; }
.fc-node .fc-shape {
  position: absolute;
  inset: 0;
  box-shadow: 0 1px 2px rgba(15,23,42,.12);
}
.fc-node .fc-body {
  position: relative;
  z-index: 2;
  padding: 6px 12px;
  text-align: center;
  max-width: 200px;
}
.fc-label { display: inline-block; white-space: pre-wrap; word-break: break-word; }
.fc-edit {
  width: 120px;
  border: none;
  outline: none;
  background: #fff;
  color: #1e293b;
  border-radius: 5px;
  padding: 3px 6px;
  font-size: 13px;
  font-weight: 600;
  text-align: center;
}
.fc-node.selected .fc-shape { outline: 2px solid #f59e0b; outline-offset: 3px; }
.fc-node.editing { cursor: text; }

/* 形状变体：浅色填充 + 深色描边；clip 形状（菱形/文档/步骤）用「外层描边色 + 内层浅色」模拟描边 */
.shape-rect .fc-shape { background: #dbeafe; border: 1.5px solid var(--el-color-primary); border-radius: 4px; }
.shape-circle .fc-shape { background: #fff; border: 1.5px solid #94a3b8; border-radius: 50%; }
.shape-circle { min-width: 72px; min-height: 72px; color: #334155; }
.shape-ellipse .fc-shape { background: #fef3c7; border: 1.5px solid #d97706; border-radius: 50%; }
.shape-ellipse { color: #78350f; }
.shape-diamond .fc-shape { background: #ef4444; clip-path: polygon(50% 0, 100% 50%, 50% 100%, 0 50%); }
.shape-diamond .fc-shape::before {
  content: ''; position: absolute; inset: 1.5px; background: var(--fc-fill, #fee2e2);
  clip-path: polygon(50% 0, 100% 50%, 50% 100%, 0 50%);
}
.shape-diamond { color: #991b1b; }
.shape-document .fc-shape { background: #a855f7; clip-path: polygon(0 0, 100% 0, 100% 84%, 50% 100%, 0 84%); }
.shape-document .fc-shape::before {
  content: ''; position: absolute; inset: 1.5px; background: var(--fc-fill, #f3e8ff);
  clip-path: polygon(0 0, 100% 0, 100% 84%, 50% 100%, 0 84%);
}
.shape-document { color: #6b21a8; }
.shape-step .fc-shape { background: var(--el-color-primary); clip-path: polygon(14% 0, 100% 0, 86% 100%, 0 100%); }
.shape-step .fc-shape::before {
  content: ''; position: absolute; inset: 1.5px; background: var(--fc-fill, #e0f2fe);
  clip-path: polygon(14% 0, 100% 0, 86% 100%, 0 100%);
}
.shape-step { color: #075985; }

/* 数据 / 流程组（对照 Visio 标准符号：数据=平行四边形、存储=圆柱、子流程=双边矩形、
   准备=六边形、手动=倒梯形、延迟=D 形半圆） */
.shape-data .fc-shape { background: #16a34a; clip-path: polygon(14% 0, 100% 0, 86% 100%, 0 100%); }
.shape-data .fc-shape::before {
  content: ''; position: absolute; inset: 1.5px; background: var(--fc-fill, #dcfce7);
  clip-path: polygon(14% 0, 100% 0, 86% 100%, 0 100%);
}
.shape-data { color: #14532d; }
.shape-database .fc-shape {
  background: #e0e7ff; border: 1.5px solid var(--el-color-primary);
  border-radius: 50% / 16%;            /* 上下都内收的圆柱身 */
}
.shape-database { color: #312e81; min-height: 48px; }
.shape-preprocess .fc-shape { background: #cffafe; border: 1.5px solid #0891b2; border-radius: 2px; }
.shape-preprocess .fc-shape::before {
  content: ''; position: absolute; top: 0; bottom: 0; left: 6px; right: 6px;
  border-left: 1.5px solid #0891b2; border-right: 1.5px solid #0891b2;
}
.shape-preprocess { color: #164e63; }
.shape-hexagon .fc-shape { background: #ea580c; clip-path: polygon(12% 0, 88% 0, 100% 50%, 88% 100%, 12% 100%, 0 50%); }
.shape-hexagon .fc-shape::before {
  content: ''; position: absolute; inset: 1.5px; background: var(--fc-fill, #ffedd5);
  clip-path: polygon(12% 0, 88% 0, 100% 50%, 88% 100%, 12% 100%, 0 50%);
}
.shape-hexagon { color: #7c2d12; }
.shape-manual .fc-shape { background: #db2777; clip-path: polygon(8% 0, 92% 0, 100% 100%, 0 100%); }
.shape-manual .fc-shape::before {
  content: ''; position: absolute; inset: 1.5px; background: var(--fc-fill, #fce7f3);
  clip-path: polygon(8% 0, 92% 0, 100% 100%, 0 100%);
}
.shape-manual { color: #831843; }
.shape-delay .fc-shape {
  background: #e2e8f0; border: 1.5px solid #64748b;
  border-radius: 4px 999px 999px 4px;   /* 右侧全圆弧的 D 形 */
}
.shape-delay { color: #1e293b; }

/* 亿图式左侧图形面板（编辑态悬浮在画布左侧，分组 + 可滚动） */
.fc-palette {
  position: absolute; left: 10px; top: 10px; z-index: 5;
  width: 60px;
  max-height: calc(100% - 20px);
  overflow-y: auto;
  background: #fff; border: 1px solid #e2e8f0; border-radius: 10px;
  box-shadow: 0 4px 14px rgba(15, 23, 42, .10);
  padding: 6px 5px;
  display: flex; flex-direction: column; gap: 2px;
}
.fc-palette::-webkit-scrollbar { width: 4px; }
.fc-palette::-webkit-scrollbar-thumb { background: #cbd5e1; border-radius: 2px; }
.fc-pal-group {
  font-size: 9px; color: #94a3b8; text-align: center;
  padding: 3px 0 2px; letter-spacing: 1px; user-select: none;
}
.fc-pal-item {
  display: flex; flex-direction: column; align-items: center; gap: 1px;
  padding: 4px 0 3px; border-radius: 7px; cursor: grab;
  border: 1px solid transparent; user-select: none;
}
.fc-pal-item:hover { background: #f1f5f9; border-color: #e2e8f0; }
.fc-pal-item:active { cursor: grabbing; }
.fc-pal-label { font-size: 10px; color: #64748b; line-height: 1.2; }
/* 预览图形配色（与画布节点一致） */
.pv-rect { fill: #dbeafe; stroke: var(--el-color-primary); stroke-width: 1.5; }
.pv-circle { fill: #fff; stroke: #94a3b8; stroke-width: 1.5; }
.pv-ellipse { fill: #fef3c7; stroke: #d97706; stroke-width: 1.5; }
.pv-diamond { fill: #fee2e2; stroke: #ef4444; stroke-width: 1.5; }
.pv-document { fill: #f3e8ff; stroke: #a855f7; stroke-width: 1.5; }
.pv-step { fill: #e0f2fe; stroke: var(--el-color-primary); stroke-width: 1.5; }
.pv-data { fill: #dcfce7; stroke: #16a34a; stroke-width: 1.5; }
.pv-database { fill: none; stroke: var(--el-color-primary); stroke-width: 1.5; }
.pv-preprocess { fill: #cffafe; stroke: #0891b2; stroke-width: 1.5; }
.pv-preprocess-line { stroke: #0891b2; stroke-width: 1.2; }
.pv-hexagon { fill: #ffedd5; stroke: #ea580c; stroke-width: 1.5; }
.pv-manual { fill: #fce7f3; stroke: #db2777; stroke-width: 1.5; }
.pv-delay { fill: #e2e8f0; stroke: #64748b; stroke-width: 1.5; }
html.dark .fc-palette { background: #1b1b24; border-color: #2a2a35; }
html.dark .fc-pal-item:hover { background: #26262f; border-color: #3a3a45; }
html.dark .fc-pal-label { color: #9aa0ad; }

/* 连线手柄 */
.fc-node .vue-flow__handle {
  width: 9px;
  height: 9px;
  background: var(--el-color-primary);
  border: 2px solid #fff;
  border-radius: 50%;
}
.fc-node .vue-flow__handle:hover { background: #0284c7; }

/* 连线标签 */
.fc-edge-label {
  font-size: 11px;
  color: #475569;
  background: #fff;
  border: 1px solid #cbd5e1;
  border-radius: 4px;
  padding: 1px 6px;
  cursor: pointer;
  white-space: nowrap;
}
.fc-edge-label.selected { border-color: #f59e0b; color: #b45309; }

/* ProseMirror 选中态：外框高亮 */
.kb-fc-wrap.ProseMirror-selectednode .kb-fc { border-color: var(--el-color-primary); }
</style>
