<template>
  <div class="page">
    <el-tabs v-model="tab">
      <!-- ============ 题库 ============ -->
      <el-tab-pane label="题库" name="bank">
        <div class="bar">
          <el-button type="primary" @click="openQuestion()">新建题目</el-button>
          <el-button type="success" plain @click="openAiGen">AI 出题（带出处）</el-button>
          <el-select v-model="qCat" placeholder="全部分类" clearable style="width: 180px"
                     @change="loadQ" class="cat-sel">
            <el-option v-for="c in categories" :key="c" :label="c" :value="c" />
          </el-select>
          <span class="count-hint">共 {{ questions.length }} 道{{ qCat ? '（' + qCat + '）' : '' }}</span>
          <el-button v-if="qCat" type="primary" plain @click="assembleByCategory">用该分类组卷</el-button>
          <el-button v-if="qSel.length" type="danger" plain @click="delQuestionsBatch">批量删除（{{ qSel.length }}）</el-button>
          <el-button @click="downloadTpl">下载模板</el-button>
          <el-button :loading="importing" @click="pickImport">导入 Excel</el-button>
          <input ref="importInput" type="file" accept=".xlsx,.xls" style="display:none" @change="doImport" />
        </div>
        <el-table v-stack-table :data="questions" border stripe v-loading="loadingQ"
                   @selection-change="(rows) => qSel = rows.map(r => r.id)" :empty-text="loadingQ ? '加载中…' : '暂无数据'">
          <el-table-column type="selection" width="46" />
          <el-table-column prop="id" label="ID" width="70"  class-name="stack-hide" />
          <el-table-column label="题型" width="90">
            <template #default="{ row }">{{ typeText(row.type) }}</template>
          </el-table-column>
          <el-table-column prop="content" label="题干" min-width="260" show-overflow-tooltip />
          <el-table-column label="出处" width="110">
            <template #default="{ row }">
              <el-link v-if="row.sourceShareId && row.sourceDocId" type="primary" :underline="false"
                       @click="jumpSourceDoc(row.sourceShareId, row.sourceDocId)">
                查看原文
              </el-link>
              <span v-else class="wk-sub">未关联</span>
            </template>
          </el-table-column>
          <el-table-column prop="difficulty" label="难度" width="70" />
          <el-table-column prop="category" label="分类" width="110" />
          <el-table-column label="操作" width="140">
            <template #default="{ row }">
              <el-button size="small" @click="openQuestion(row)">编辑</el-button>
              <el-button size="small" type="danger" @click="delQuestion(row)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <!-- ============ 试卷 ============ -->
      <el-tab-pane label="试卷" name="papers">
        <div class="bar">
          <el-button type="primary" @click="openPaper()">新建试卷</el-button>
          <span class="count-hint">共 {{ papers.length }} 份</span>
          <el-button v-if="pSel.length" type="danger" plain @click="delPapersBatch">批量删除（{{ pSel.length }}）</el-button>
          <el-button plain @click="openDeleted">已删除</el-button>
          <span class="mock-hint">「模拟卷」开关：全站学员的「模拟练习」固定用这份卷，同时只能有一份</span>
        </div>
        <el-table v-stack-table :data="papers" border stripe v-loading="loadingP"
                   @selection-change="(rows) => pSel = rows.map(r => r.id)" :empty-text="loadingP ? '加载中…' : '暂无数据'">
          <el-table-column type="selection" width="46" />
          <el-table-column prop="id" label="ID" width="70"  class-name="stack-hide" />
          <el-table-column prop="title" label="标题" min-width="160" />
          <el-table-column prop="questionCount" label="题量" width="80" />
          <el-table-column prop="totalScore" label="满分" width="80" />
          <el-table-column prop="passScore" label="及格" width="80" />
          <el-table-column label="模拟卷" width="92">
            <template #default="{ row }">
              <el-switch :model-value="row.mockEnabled === true" :loading="mockSaving === row.id"
                         :disabled="row.status !== 'PUBLISHED'"
                         @change="(v) => toggleMock(row, v)" />
            </template>
          </el-table-column>
          <el-table-column label="练习" width="80">
            <template #default="{ row }">
              <el-tag :type="row.practiceEnabled === false ? 'info' : 'success'" size="small" effect="plain">
                {{ row.practiceEnabled === false ? '关闭' : '开启' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="86">
            <template #default="{ row }">
              <el-tag :type="row.status === 'PUBLISHED' ? 'success' : 'info'" size="small" effect="plain">
                {{ row.status === 'PUBLISHED' ? '已发布' : '草稿' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作" min-width="220">
            <template #default="{ row }">
              <el-button size="small" type="primary" @click="openAssemble(row)">组卷</el-button>
              <el-button size="small" @click="openPaper(row)">编辑</el-button>
              <el-button size="small" type="danger" @click="delPaper(row)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <!-- ============ 易错条款 ============ -->
      <el-tab-pane label="易错条款" name="weak">
        <div class="bar weak-bar">
          <el-select v-model="weakShareId" placeholder="全部可读空间" clearable style="width: 190px" @change="loadWeak">
            <el-option v-for="s in aiSpaces" :key="s.id" :label="s.name" :value="s.id" />
          </el-select>
          <el-input v-model="weakKeyword" placeholder="筛选文档 / 条款 / 题干" clearable style="width: 210px" />
          <el-switch v-model="weakMinFive" active-text="作答≥5次" @change="loadWeak" />
          <el-switch v-model="weakOnlyOutdated" active-text="仅看已改版" />
          <el-switch v-model="weakOnlyHighWrong" active-text="错误率≥30%" />
          <el-button plain :loading="loadingW" @click="loadWeak">刷新</el-button>
          <el-button plain :disabled="!shownWeakItems.length" @click="exportWeakCsv">导出 CSV</el-button>
          <el-button type="warning" plain :loading="retrainBusy" :disabled="!shownWeakItems.length" @click="buildRetrainPaper">一键组复训卷</el-button>
          <el-button type="success" plain style="margin-left:auto" @click="openAiGen">AI 出题补出处</el-button>
        </div>

        <div class="weak-kpis" v-if="weakData">
          <div class="wk-it clickable" :class="{ active: !weakOnlyOutdated && !weakOnlyHighWrong && !weakKeyword.trim() }"
               title="点击清空筛选" @click="resetWeakFilters">
            <b>{{ weakData.totalClauses || 0 }}</b><span>监控条款</span>
          </div>
          <div class="wk-it"><b>{{ weakData.totalAttempts || 0 }}</b><span>累计作答</span></div>
          <div class="wk-it"><b>{{ pctText(weakData.overallWrongRate) }}</b><span>综合错误率</span></div>
          <div class="wk-it clickable" :class="{ warn: (weakData.outdatedDocs || 0) > 0, active: weakOnlyOutdated }"
               title="点击筛选原文已改版条款" @click="weakOnlyOutdated = !weakOnlyOutdated">
            <b>{{ weakData.outdatedDocs || 0 }}</b><span>原文已改版</span>
          </div>
          <div class="wk-it" :class="{ warn: (weakData.unlinkedQuestions || 0) > 0 }">
            <b>{{ weakData.unlinkedQuestions || 0 }}</b><span>未绑定出处题</span>
          </div>
          <div v-if="weakFiltered" class="wk-filter-tip">
            当前显示 <b>{{ shownWeakItems.length }}</b> / {{ (weakData.items || []).length }} 条
            <el-button link type="primary" size="small" @click="resetWeakFilters">清空筛选</el-button>
          </div>
        </div>

        <el-alert v-if="weakData && weakData.unlinkedQuestions > 0" type="info" :closable="false" show-icon
                  style="margin-bottom:10px"
                  :title="'另有 ' + weakData.unlinkedQuestions + ' 道历史题目未记录来源文档，不计入本表。新题用「AI 出题（带出处）」生成会自动关联原文段落。'" />

        <el-table v-stack-table :data="shownWeakItems" border stripe v-loading="loadingW"
                  :empty-text="loadingW ? '加载中…' : (weakFiltered ? '当前筛选条件下暂无匹配条款，可清空筛选重试' : '暂无带出处的条款数据：点右上角「AI 出题补出处」即可开始统计')">
          <el-table-column type="expand">
            <template #default="{ row }">
              <div class="weak-exp">
                <div v-for="q in row.questions" :key="q.questionId" class="we-row">
                  <el-tag size="small" effect="plain">{{ typeText(q.type) }}</el-tag>
                  <span class="we-t">{{ q.content }}</span>
                  <span class="we-s">作答 {{ q.attempts }} · 错误 {{ pctText(q.wrongRate) }}</span>
                  <span v-if="q.topWrongAnswer" class="we-s">误选 {{ q.topWrongAnswer }}</span>
                  <el-button size="small" link type="primary" @click="editWeakQuestion(q.questionId)">编辑</el-button>
                </div>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="来源文档" min-width="150">
            <template #default="{ row }">
              <el-link type="primary" :underline="false" @click="jumpSourceDoc(row.shareId, row.docId)">
                {{ row.docTitle }}
              </el-link>
              <div v-if="row.docOutdated" class="wk-warn">原文已改版，建议核对</div>
            </template>
          </el-table-column>
          <el-table-column prop="sourceQuote" label="原文条款摘录" min-width="260" show-overflow-tooltip />
          <el-table-column label="题 / 作答" width="96" align="center">
            <template #default="{ row }">{{ row.questionCount }} / {{ row.attempts }}</template>
          </el-table-column>
          <el-table-column label="错误率" width="118" align="center">
            <template #default="{ row }">
              <el-tag size="small" :type="rateType(row.wrongRate, row.lowSample)" effect="plain">
                {{ row.attempts ? pctText(row.wrongRate) : '未作答' }}
              </el-tag>
              <div v-if="row.lowSample && row.attempts > 0" class="wk-sub">样本不足(&lt;5)</div>
            </template>
          </el-table-column>
          <el-table-column label="高频误选" min-width="150">
            <template #default="{ row }">
              <template v-if="row.topWrongAnswer">
                <b>{{ row.topWrongAnswer }}</b>（{{ row.topWrongCount }}次）
                <div v-if="row.topWrongText" class="wk-sub">{{ row.topWrongText }}</div>
              </template>
              <span v-else class="wk-sub">—</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="146" align="center">
            <template #default="{ row }">
              <el-button size="small" link type="primary" @click="jumpSourceDoc(row.shareId, row.docId)">修订原文</el-button>
              <el-button v-if="row.docOutdated" size="small" link type="success"
                         :loading="ackingKey === row.shareId + ':' + row.docId + ':' + row.sourceQuote"
                         @click="ackClauseSource(row)">已核对</el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>
    </el-tabs>

    <!-- 题目弹窗 -->
    <el-dialog v-model="qDlg" :title="editingQ ? '编辑题目' : '新建题目'" width="min(640px, 94vw)">
      <el-form label-width="80px">
        <el-form-item label="题型">
          <el-select v-model="qForm.type" @change="onTypeChange">
            <el-option v-for="t in ['SINGLE','MULTI','JUDGE','FILL','ESSAY']" :key="t" :value="t" :label="typeText(t)" />
          </el-select>
        </el-form-item>
        <el-form-item label="题干"><el-input v-model="qForm.content" type="textarea" :rows="3" /></el-form-item>
        <el-form-item label="解析"><el-input v-model="qForm.analysis" type="textarea" :rows="2" /></el-form-item>
        <el-form-item label="难度"><el-input-number v-model="qForm.difficulty" :min="1" :max="5" /></el-form-item>
        <el-form-item label="分类"><el-input v-model="qForm.category" placeholder="如：网络安全" /></el-form-item>
        <el-form-item label="来源文档">
          <div class="q-src-box">
            <div class="q-src-pick">
              <el-select v-model="qForm.sourceShareId" clearable filterable placeholder="选择空间（可选）"
                         style="flex:1" @change="onQuestionSpaceChange">
                <el-option v-for="s in aiSpaces" :key="s.id" :label="s.name" :value="s.id" />
              </el-select>
              <el-select v-model="qForm.sourceDocId" clearable filterable placeholder="选择文档（可选）"
                         style="flex:1.2" :loading="qSrcLoadingDocs" :disabled="!qForm.sourceShareId"
                         @change="onQuestionDocChange">
                <el-option v-for="d in qSrcDocs" :key="d.id" :label="d.title" :value="d.id" />
              </el-select>
            </div>
            <div v-if="qForm.sourceDocId && qForm.sourceShareId" class="q-src-top">
              <el-link type="primary" :underline="false" @click="jumpSourceDoc(qForm.sourceShareId, qForm.sourceDocId)">
                打开文档 #{{ qForm.sourceDocId }}
              </el-link>
              <el-button text type="danger" size="small" @click="clearQuestionSource">解除关联</el-button>
            </div>
            <el-input v-if="qForm.sourceDocId && qForm.sourceShareId"
                      v-model="qForm.sourceQuote" type="textarea" :rows="2"
                      placeholder="粘贴原文条款摘录，便于在「易错条款」表里精确归因" />
          </div>
        </el-form-item>

        <el-form-item v-if="hasOptions" label="选项">
          <div class="opts">
            <div v-for="(o, i) in qForm.options" :key="i" class="orow">
              <span class="lab">{{ String.fromCharCode(65 + i) }}</span>
              <el-input v-model="o.content" placeholder="选项内容" class="oc" />
              <el-checkbox v-model="o.isCorrect">正确</el-checkbox>
              <el-button text type="danger" size="small" @click="qForm.options.splice(i, 1)">删</el-button>
            </div>
            <el-button size="small" @click="qForm.options.push({ label: '', content: '', isCorrect: false })">+ 添加选项</el-button>
          </div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="qDlg = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="saveQuestion">保存</el-button>
      </template>
    </el-dialog>

    <!-- 试卷弹窗 -->
    <el-dialog v-model="pDlg" :title="editingP ? '编辑试卷' : '新建试卷'" width="min(520px, 94vw)">
      <el-form label-width="80px">
        <el-form-item label="标题"><el-input v-model="pForm.title" /></el-form-item>
        <el-form-item label="说明"><el-input v-model="pForm.description" type="textarea" :rows="2" /></el-form-item>
        <el-form-item label="及格分"><el-input-number v-model="pForm.passScore" :min="0" /></el-form-item>
        <el-form-item label="时长(分)"><el-input-number v-model="pForm.durationMin" :min="0" /></el-form-item>
        <el-form-item label="允许模拟">
          <el-switch v-model="pForm.practiceEnabled" />
          <span class="form-hint">开启后学员可选「练习模式」：答一题判一题看解析，不计成绩</span>
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="pForm.status"><el-option value="PUBLISHED" label="已发布" /><el-option value="DRAFT" label="草稿" /></el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="pDlg = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="savePaper">保存</el-button>
      </template>
    </el-dialog>

    <!-- 组卷弹窗 -->
    <el-dialog v-model="aDlg" :title="'组卷：' + (selPaper ? selPaper.title : '')" width="min(680px, 94vw)">
      <el-alert v-if="assembleNote" type="info" :closable="false" :title="assembleNote" style="margin-bottom:10px" />
      <div class="bar">
        <el-input v-model="qSearch" placeholder="筛选题干关键词" class="sf" />
        <div class="score-set">
          <span class="ss-lab">总分</span>
          <el-input-number v-model="aTotal" :min="1" :max="2000" size="small" style="width:110px" />
          <el-button size="small" plain @click="applyTotal">按总分分配</el-button>
          <span class="ss-lab">及格</span>
          <el-input-number v-model="aPass" :min="0" :max="2000" size="small" style="width:110px" />
        </div>
      </div>
      <el-table v-stack-table :data="filteredQ" border max-height="420">
        <el-table-column width="50">
          <template #default="{ row }">
            <el-checkbox v-model="pick[row.id]" />
          </template>
        </el-table-column>
        <el-table-column prop="content" label="题干" min-width="240" show-overflow-tooltip />
        <el-table-column label="题型" width="80"><template #default="{ row }">{{ typeText(row.type) }}</template></el-table-column>
        <el-table-column label="分值" width="110">
          <template #default="{ row }">
            <el-input-number v-model="scores[row.id]" :min="0" :disabled="!pick[row.id]" size="small" />
          </template>
        </el-table-column>
      </el-table>
      <template #footer>
        <el-button @click="aDlg = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="doAssemble">保存组卷</el-button>
      </template>
    </el-dialog>

    <!-- 按分类组卷：先定总分/及格分，保存时平均分配到各题 -->
    <el-dialog v-model="catDlg" title="按分类组卷" width="min(420px, 94vw)">
      <div class="cat-form">
        <div class="cf-row"><span>分类</span><b>{{ qCat }}</b></div>
        <div class="cf-row"><span>题数</span><b>{{ catCount }} 题</b></div>
        <div class="cf-row"><span>总分</span><el-input-number v-model="catTotal" :min="1" :max="2000" /></div>
        <div class="cf-row"><span>及格分</span><el-input-number v-model="catPass" :min="0" :max="2000" /></div>
        <div class="cf-tip">总分按题数平均分配（余数补给前面的题），生成后可在试卷里继续调整。</div>
      </div>
      <template #footer>
        <el-button @click="catDlg = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="confirmCatAssemble">生成试卷</el-button>
      </template>
    </el-dialog>
  </div>

    <el-dialog v-model="importDlg" title="题库导入结果" width="min(520px, 94vw)">
      <p class="imp-sum">
        成功导入 <b>{{ importResult.imported }}</b> 道，跳过空行 <b>{{ importResult.skipped || 0 }}</b> 行，
        失败 <b class="imp-bad">{{ importResult.failedCount || 0 }}</b> 行。
      </p>
      <el-table v-if="(importResult.failed || []).length" :data="importResult.failed" border size="small" max-height="320">
        <el-table-column prop="row" label="行号" width="80" />
        <el-table-column prop="reason" label="失败原因" />
      </el-table>
      <p v-else class="imp-ok">没有失败行。</p>
      <template #footer>
        <el-button type="primary" @click="importDlg = false">知道了</el-button>
      </template>
    </el-dialog>

    <!-- 已删除试卷（N147）：删卷只打标记，成绩保留，可恢复成草稿 -->
    <el-dialog v-model="deletedDlg" title="已删除的试卷" width="min(640px, 94vw)">
      <p class="mock-hint" style="margin:0 0 10px">
        删除试卷不再清除考生的考试记录，历史成绩仍可查询。恢复后试卷为「草稿」状态，确认题目后再发布。
      </p>
      <el-table v-loading="deletedLoading" :data="deletedPapers" border stripe size="small" :empty-text="deletedLoading ? '加载中…' : '暂无数据'">
        <el-table-column prop="id" label="ID" width="70" />
        <el-table-column prop="title" label="标题" min-width="180" />
        <el-table-column prop="questionCount" label="题量" width="70" />
        <el-table-column prop="totalScore" label="总分" width="70" />
        <el-table-column label="操作" width="150" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" :loading="restoringId === row.id" @click="doRestorePaper(row)">恢复</el-button>
            <el-button link type="danger" :loading="purgingId === row.id" @click="doPurgePaper(row)">彻底删除</el-button>
          </template>
        </el-table-column>
        <template #empty><span class="mock-hint">没有已删除的试卷</span></template>
      </el-table>
      <template #footer>
        <el-button @click="deletedDlg = false">关闭</el-button>
      </template>
    </el-dialog>

    <!-- AI 出题（带段落出处编号校验） -->
    <el-dialog v-model="aiDlg" title="AI 出题（自动记录原文出处）" width="min(760px, 94vw)" :close-on-click-modal="false">
      <el-form label-width="82px" size="default">
        <div class="ai-grid">
          <el-form-item label="知识空间">
            <el-select v-model="aiForm.shareId" filterable placeholder="选择空间" style="width:100%" @change="onAiSpaceChange">
              <el-option v-for="s in aiSpaces" :key="s.id" :label="s.name" :value="s.id" />
            </el-select>
          </el-form-item>
          <el-form-item label="指定文档">
            <el-select v-model="aiForm.docIds" multiple collapse-tags filterable clearable
                       placeholder="留空=自动取最近文档" style="width:100%" :loading="aiLoadingDocs">
              <el-option v-for="d in aiDocs" :key="d.id" :label="d.title" :value="d.id" />
            </el-select>
          </el-form-item>
        </div>
        <el-form-item label="出题主题">
          <el-input v-model="aiForm.topic" placeholder="如：手卫生规范与院感防控要点" />
        </el-form-item>
        <div class="ai-grid3">
          <el-form-item label="题量">
            <el-input-number v-model="aiForm.count" :min="1" :max="20" style="width:110px" />
          </el-form-item>
          <el-form-item label="难度">
            <el-select v-model="aiForm.difficulty" style="width:110px">
              <el-option :value="0" label="不限" />
              <el-option v-for="n in 5" :key="n" :value="n" :label="'难度 ' + n" />
            </el-select>
          </el-form-item>
          <el-form-item label="分类">
            <el-input v-model="aiForm.category" placeholder="如：院感规范" />
          </el-form-item>
        </div>
        <el-form-item label="题型">
          <el-checkbox-group v-model="aiForm.types">
            <el-checkbox value="SINGLE">单选</el-checkbox>
            <el-checkbox value="MULTI">多选</el-checkbox>
            <el-checkbox value="JUDGE">判断</el-checkbox>
            <el-checkbox value="FILL">填空</el-checkbox>
            <el-checkbox value="ESSAY">简答</el-checkbox>
          </el-checkbox-group>
        </el-form-item>
      </el-form>

      <div class="ai-act">
        <el-button type="primary" :loading="aiGenerating" :disabled="!aiForm.shareId || !aiForm.topic.trim() || !aiForm.types.length" @click="runAiGen">
          {{ aiGenerating ? '正在读取段落并出题…' : '生成候选题目' }}
        </el-button>
        <span v-if="aiModel" class="wk-sub">模型：{{ aiModel }}</span>
      </div>

      <el-alert v-for="(w, wi) in aiWarnings" :key="wi" type="warning" :closable="false" show-icon
                :title="w" style="margin-top:8px" />

      <div v-if="aiCandidates.length" class="ai-cands">
        <div v-for="(c, i) in aiCandidates" :key="i" class="ai-cand">
          <div class="ac-hd">
            <el-checkbox v-model="c._pick" />
            <el-tag size="small" effect="plain">{{ typeText(c.type) }}</el-tag>
            <el-tag v-if="c.sourceDocId" size="small" type="success" effect="plain">
              出处 {{ c.sourceRef }} · {{ c.sourceDocTitle }}
            </el-tag>
            <el-tag v-else size="small" type="warning" effect="plain">未匹配出处，请核对</el-tag>
          </div>
          <div class="ac-q">{{ c.content }}</div>
          <div v-if="c.options?.length" class="ac-opts">
            <span v-for="o in c.options" :key="o.label" :class="{ ok: o.isCorrect }">{{ o.label }}.{{ o.content }}</span>
          </div>
          <div v-if="c.sourceQuote" class="ac-quote">「{{ c.sourceQuote }}」</div>
          <div v-if="c.analysis" class="ac-ana">解析：{{ c.analysis }}</div>
        </div>
      </div>

      <template #footer>
        <el-button @click="aiDlg = false">关闭</el-button>
        <el-button type="primary" :loading="aiSaving" :disabled="!aiPickCount" @click="saveAiCandidates">
          保存勾选题目到题库（{{ aiPickCount }}）
        </el-button>
      </template>
    </el-dialog>
</template>

<script setup>
import { ref, reactive, computed, onMounted, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { errMsg } from '../../utils/errMsg'
import { listMyShares, listShareDocs } from '../../api/docShare'
import {
  adminQuestions, adminCreateQuestion, adminUpdateQuestion, adminDeleteQuestion, adminGetQuestion,
  adminPapers, adminCreatePaper, adminUpdatePaper, adminDeletePaper, adminAssemble,
  adminBatchDeleteQuestions, adminBatchDeletePapers, adminSetPaperMock,
  adminAiGenerateQuestions, adminBatchCreateQuestions, examWeakClauses, adminAckQuestionSource,
  listDeletedPapers, restorePaper, purgePaper,
  importQuestions, downloadQuestionsTemplate
} from '../../api/training'

const route = useRoute()
const router = useRouter()

const tab = ref('bank')
const qCat = ref('')
const questions = ref([])
const loadingQ = ref(true)   // 挂载即请求，初值 true 避免首帧闪「暂无数据」
const papers = ref([])
// 已删除试卷（N147：删卷只打标记，成绩保留，可从这里恢复）
const deletedPapers = ref([])
const deletedDlg = ref(false)
const deletedLoading = ref(false)
const restoringId = ref(null)
const loadingP = ref(true)
// 多选删除
const qSel = ref([])
const pSel = ref([])
// 切换页签 / 改筛选都清掉勾选：留着已删除的行会带着脏 id 去请求
watch(tab, (t) => {
  qSel.value = []; pSel.value = []
  if (t === 'weak') { loadSpaces(); loadWeak() }
})
watch(qCat, () => { qSel.value = [] })

const typeText = (t) => ({ SINGLE: '单选', MULTI: '多选', JUDGE: '判断', FILL: '填空', ESSAY: '简答' }[t] || t)
// 分类列表从当前题目里提取：AI 批量出题后分类会杂，靠它快速归堆
const categories = computed(() => {
  const set = new Set()
  for (const q of questions.value) {
    const c = (q.category || '').trim()
    if (c) set.add(c)
  }
  return [...set].sort()
})
const hasOptions = computed(() => ['SINGLE', 'MULTI', 'JUDGE'].includes(qForm.value.type))

// 题目
const qDlg = ref(false)
const editingQ = ref(null)
let qLoadSeq = 0   // 题目详情请求代次（防回填竞态）
const saving = ref(false)
const qForm = ref(blankQ())
function blankQ() {
  return {
    type: 'SINGLE', content: '', analysis: '', difficulty: 1, category: '',
    sourceShareId: null, sourceDocId: null, sourceQuote: '', sourceDocUpdatedAt: null,
    clearSource: false,
    options: [{ label: 'A', content: '', isCorrect: false }],
  }
}
function clearQuestionSource() {
  qForm.value.sourceShareId = null
  qForm.value.sourceDocId = null
  qForm.value.sourceQuote = ''
  qForm.value.sourceDocUpdatedAt = null
  qForm.value.clearSource = true
  qSrcDocs.value = []
}
const qSrcDocs = ref([])
const qSrcLoadingDocs = ref(false)
async function loadQuestionSpaceDocs(sid) {
  qSrcDocs.value = []
  if (!sid) return
  qSrcLoadingDocs.value = true
  try {
    const { data } = await listShareDocs(sid)
    qSrcDocs.value = (data || []).filter((d) => d && !d.inbox)
  } catch { qSrcDocs.value = [] }
  finally { qSrcLoadingDocs.value = false }
}
function onQuestionSpaceChange(sid) {
  qForm.value.sourceDocId = null
  qForm.value.sourceQuote = ''
  qForm.value.sourceDocUpdatedAt = null
  if (!sid) {
    qForm.value.clearSource = true
    qSrcDocs.value = []
  } else {
    qForm.value.clearSource = false
    loadQuestionSpaceDocs(sid)
  }
}
function onQuestionDocChange(did) {
  qForm.value.sourceDocUpdatedAt = null
  if (!did) {
    qForm.value.sourceQuote = ''
    qForm.value.clearSource = true
  } else {
    qForm.value.clearSource = false
  }
}
function jumpSourceDoc(shareId, docId) {
  if (!shareId || !docId) return
  router.push(`/doc-shares/${shareId}?doc=${docId}`)
}
const onTypeChange = () => { if (hasOptions.value && (!qForm.value.options || !qForm.value.options.length)) qForm.value.options = [{ label: 'A', content: '', isCorrect: false }] }

const openQuestion = async (row) => {
  editingQ.value = row || null
  // 代次要在这里也自增（审查 r11 High）：新建入口本来不 bump，慢回填的旧请求会覆盖空白表单
  const seq = ++qLoadSeq
  if (!row) {
    qForm.value = blankQ()
    qSrcDocs.value = []
    loadSpaces()
    qDlg.value = true
    return
  }
  // 列表接口为了省流量不返回 options；直接拿列表行会得到空选项，保存就把原选项清空了
  // 请求代次守卫（审查 r10 High）：回填完成前用户可能关闭弹窗/切到另一题，晚到的响应不能覆盖
  qForm.value = { ...blankQ(), ...row, options: [], clearSource: false }
  qSrcDocs.value = []
  loadSpaces()
  if (row.sourceShareId) loadQuestionSpaceDocs(row.sourceShareId)
  qDlg.value = true
  try {
    const { data } = await adminGetQuestion(row.id)
    if (seq !== qLoadSeq || !qDlg.value) return
    const opts = (data.options || []).map((o) => ({ label: o.label, content: o.content, isCorrect: !!o.isCorrect }))
    qForm.value = {
      ...data,
      clearSource: false,
      options: opts.length ? opts : [{ label: 'A', content: '', isCorrect: false }],
    }
    if (data.sourceShareId && !qSrcDocs.value.length) loadQuestionSpaceDocs(data.sourceShareId)
  } catch (e) {
    if (seq !== qLoadSeq) return
    ElMessage.error(errMsg(e, '读取题目详情失败'))
    qDlg.value = false
  }
}
const saveQuestion = () => {
  saving.value = true
  const f = qForm.value
  // 保存前校验（审查 r10 High）：空题干 / 空选项 / 无正确项不能入库——
  // 后端不校验，脏数据会直接影响考生（无答案题/0 分题）
  const content = String(f.content || '').trim()
  if (!content) { ElMessage.warning('题干不能为空'); saving.value = false; return }
  const q = {
    type: f.type, content, analysis: f.analysis, difficulty: f.difficulty, category: f.category,
    sourceShareId: f.clearSource ? null : f.sourceShareId,
    sourceDocId: f.clearSource ? null : f.sourceDocId,
    sourceQuote: f.clearSource ? null : f.sourceQuote,
    sourceDocUpdatedAt: f.clearSource ? null : f.sourceDocUpdatedAt,
  }
  const opts = hasOptions.value ? f.options.map((o, i) => ({ label: String.fromCharCode(65 + i), content: String(o.content || '').trim(), isCorrect: !!o.isCorrect })) : []
  if (hasOptions.value) {
    if (opts.length < 2) { ElMessage.warning('客观题至少需要 2 个选项'); saving.value = false; return }
    if (opts.some((o) => !o.content)) { ElMessage.warning('存在空选项，请补全内容或删掉该行'); saving.value = false; return }
    const correct = opts.filter((o) => o.isCorrect).length
    if (f.type === 'SINGLE' || f.type === 'JUDGE') {
      if (correct !== 1) { ElMessage.warning(f.type === 'SINGLE' ? '单选题必须有且只有 1 个正确项' : '判断题必须有且只有 1 个正确项'); saving.value = false; return }
    } else if (f.type === 'MULTI' && correct < 2) {
      ElMessage.warning('多选题至少要有 2 个正确项'); saving.value = false; return
    }
  }
  const req = editingQ.value
    ? adminUpdateQuestion(editingQ.value.id, q, opts)
    : adminCreateQuestion(q, opts)
  // 若编辑时点过「解除关联」，显式透传 clearSource 避免被后端视为「未改动」
  const saveReq = (editingQ.value && f.clearSource)
    ? import('../../api/request').then(({ default: api }) => api.put('/admin/exams/questions/' + editingQ.value.id, { question: q, options: opts, clearSource: true }))
    : req
  saveReq.then(() => {
    ElMessage.success('已保存')
    qDlg.value = false
    loadQ()
    if (tab.value === 'weak') loadWeak()
  })
    .catch(e => ElMessage.error(errMsg(e, '保存失败')))
    .finally(() => saving.value = false)
}
const delQuestion = (row) => ElMessageBox.confirm('确定删除该题目？关联试卷将丢失此题目。', '提示', { type: 'warning' })
  .then(() => adminDeleteQuestion(row.id)).then(() => { ElMessage.success('已删除'); loadQ() })
  // 删除失败不能静默（审查 r10 Medium）：网络/权限/外键失败要让用户知道，否则以为已删
  .catch((e) => { if (e !== 'cancel' && e !== 'close') ElMessage.error(errMsg(e, '删除失败')) })

/** 批量删除题目：把影响面说清楚（不是不可逆到说不清，但试卷关联会被清） */
const delQuestionsBatch = () => ElMessageBox.confirm(
  `确定删除选中的 ${qSel.value.length} 道题目？\n\n这些题目在相关试卷里的关联也会一并移除，试卷总分会重新计算。`,
  '批量删除', { type: 'warning', confirmButtonText: '删除', confirmButtonClass: 'el-button--danger' },
)
  .then(() => adminBatchDeleteQuestions(qSel.value))
  .then((r) => {
    ElMessage.success(`已删除 ${r.data?.deleted ?? qSel.value.length} 道题目`)
    qSel.value = []
    loadQ()
    loadP()   // 试卷总分/题量可能被重算，顺手刷新
  })
  .catch((e) => { if (e !== 'cancel' && e !== 'close') ElMessage.error(errMsg(e, '批量删除失败')) })

// 试卷
const pDlg = ref(false)
const editingP = ref(null)
const pForm = ref(blankP())
function blankP() { return { title: '', description: '', passScore: 60, durationMin: 0, status: 'PUBLISHED', practiceEnabled: true } }
const openPaper = (row) => { editingP.value = row || null; pForm.value = row ? { ...row, practiceEnabled: row.practiceEnabled !== false } : blankP(); pDlg.value = true }
const savePaper = () => {
  saving.value = true
  const f = pForm.value
  // 带上 practiceEnabled / mockEnabled：后端 adminSavePaper 是整实体 save，
  // 请求体漏字段会把库里已有值覆盖成 null（审查 r11 High：组卷后模拟卷标记被清掉）
  const p = {
    title: f.title, description: f.description, passScore: f.passScore, durationMin: f.durationMin,
    status: f.status, practiceEnabled: f.practiceEnabled !== false, mockEnabled: !!f.mockEnabled,
  }
  const req = editingP.value ? adminUpdatePaper(editingP.value.id, p) : adminCreatePaper(p)
  req.then(() => { ElMessage.success('已保存'); pDlg.value = false; loadP() })
    .catch(e => ElMessage.error(errMsg(e, '保存失败')))
    .finally(() => saving.value = false)
}
const openDeleted = async () => {
  deletedDlg.value = true
  deletedLoading.value = true
  try {
    const { data } = await listDeletedPapers()
    deletedPapers.value = data || []
  } catch (e) {
    ElMessage.error(errMsg(e, '加载已删除试卷失败'))
  } finally {
    deletedLoading.value = false
  }
}

const purgingId = ref(0)
/** 彻底删除试卷：不可撤销，且课程若绑定该卷为结业考试需先解绑（后端会拦并给提示） */
const doPurgePaper = async (row) => {
  try {
    await ElMessageBox.confirm(
      `彻底删除试卷「${row.title}」？试卷与组卷记录会被物理删除，不可恢复；学员的历史成绩仍保留。`,
      '彻底删除', { type: 'warning', confirmButtonText: '彻底删除', cancelButtonText: '取消' }
    )
  } catch { return }
  purgingId.value = row.id
  try {
    await purgePaper(row.id)
    ElMessage.success('已彻底删除：' + row.title)
    deletedPapers.value = deletedPapers.value.filter((x) => x.id !== row.id)
  } catch (e) {
    ElMessage.error(errMsg(e, '彻底删除失败'))
  } finally { purgingId.value = 0 }
}

const doRestorePaper = async (row) => {
  restoringId.value = row.id
  try {
    await restorePaper(row.id)
    ElMessage.success('已恢复为草稿：' + row.title)
    deletedPapers.value = deletedPapers.value.filter((x) => x.id !== row.id)
    loadP()
  } catch (e) {
    ElMessage.error(errMsg(e, '恢复失败'))
  } finally {
    restoringId.value = null
  }
}

const delPaper = (row) => ElMessageBox.confirm('删除后试卷从列表移除，但考生的历史成绩会保留，可在「已删除」里恢复。确定删除？', '提示', { type: 'warning' })
  .then(() => adminDeletePaper(row.id)).then(() => { ElMessage.success('已删除'); loadP() })
  .catch((e) => { if (e !== 'cancel' && e !== 'close') ElMessage.error(errMsg(e, '删除失败')) })

// 模拟卷：试卷自身的属性，直接在列表里拨开关（2026-10-21 改）
const mockSaving = ref(0)
async function toggleMock(row, enabled) {
  if (enabled) {
    const ok = await ElMessageBox.confirm(
      `把《${row.title}》设为全站模拟卷？\n\n学员端「模拟练习」会固定进入这份卷，原来设的那份自动取消。`,
      '设为模拟卷', { type: 'info', confirmButtonText: '确定' },
    ).then(() => true).catch(() => false)
    if (!ok) return
  }
  mockSaving.value = row.id
  try {
    await adminSetPaperMock(row.id, enabled)
    ElMessage.success(enabled ? '已设为模拟卷' : '已取消模拟卷')
    loadP()
  } catch (e) {
    ElMessage.error(errMsg(e, '保存失败'))
    loadP()
  } finally {
    mockSaving.value = 0
  }
}

/** 批量删除试卷：考试记录会一并删除，提示要比单条更醒目 */
const delPapersBatch = () => ElMessageBox.confirm(
  `确定删除选中的 ${pSel.value.length} 份试卷？\n\n试卷会从列表移除，但考生的历史成绩保留，可在「已删除」里恢复。`,
  '批量删除', { type: 'warning', confirmButtonText: '删除', confirmButtonClass: 'el-button--danger' },
)
  .then(() => adminBatchDeletePapers(pSel.value))
  .then((r) => {
    ElMessage.success(`已删除 ${r.data?.deleted ?? pSel.value.length} 份试卷`)
    pSel.value = []
    loadP()
  })
  .catch((e) => { if (e !== 'cancel' && e !== 'close') ElMessage.error(errMsg(e, '批量删除失败')) })

// 组卷
const aDlg = ref(false)
const selPaper = ref(null)
const assembleNote = ref('勾选题目并设置分值，保存后自动计算总分与题量。')
const qSearch = ref('')
const pick = reactive({})
const scores = reactive({})
const aTotal = ref(100)   // 组卷目标总分（按勾选题平均分配）
const aPass = ref(60)     // 及格分（保存时写回试卷）
/** 把总分平均分到已勾选的题目上（余数补给前面的题），管理员不用逐题算分值 */
function applyTotal() {
  const ids = Object.keys(pick).filter((id) => pick[id])
  if (!ids.length) { ElMessage.warning('先勾选题目'); return }
  const total = Math.max(1, Number(aTotal.value) || 0)
  const base = Math.floor(total / ids.length)
  let rem = total % ids.length
  ids.forEach((id) => { scores[id] = base + (rem > 0 ? 1 : 0); if (rem > 0) rem -= 1 })
}
const filteredQ = computed(() => questions.value.filter(q => !qSearch.value || (q.content || '').includes(qSearch.value)))
const openAssemble = (row) => {
  selPaper.value = row
  // 用当前试卷的值初始化（审查 r12）：原来沿用上一份卷/默认值，直接保存会把及格分改错
  aTotal.value = row && row.totalScore > 0 ? row.totalScore : 100
  aPass.value = Number(row?.passScore ?? 60)
  for (const k in pick) delete pick[k]
  for (const k in scores) delete scores[k]
  aDlg.value = true
}
const doAssemble = () => {
  const items = Object.keys(pick).filter(id => pick[id]).map(id => ({ questionId: Number(id), score: scores[id] || 0 }))
  if (!items.length) { ElMessage.warning('请至少勾选一题'); return }
  // 及格分不能高于总分（总分 = 各题分值之和）
  const sum = items.reduce((s, it) => s + it.score, 0)
  if (aPass.value > sum) { ElMessage.warning(`及格分（${aPass.value}）不能高于总分（${sum}）`); return }
  saving.value = true
  adminAssemble(selPaper.value.id, items)
    .then(() => {
      // 组卷后写回及格分（试卷表单里也能改，这里让组卷一步到位）。
      // 回写失败不能再报「组卷失败」——组卷其实已经生效（审查 r12）
      if (selPaper.value && selPaper.value.passScore !== aPass.value) {
        const s = selPaper.value
        return adminUpdatePaper(s.id, {
          title: s.title, description: s.description, passScore: aPass.value,
          durationMin: s.durationMin, status: s.status,
          practiceEnabled: s.practiceEnabled !== false, mockEnabled: !!s.mockEnabled,
        }).catch((e) => {
          ElMessage.warning('组卷已生效，但及格分回写失败：' + errMsg(e, '请到试卷编辑里手动改'))
        })
      }
      return null
    })
    .then(() => { ElMessage.success('组卷成功'); aDlg.value = false; loadP() })
    .catch(e => ElMessage.error(errMsg(e, '组卷失败')))
    .finally(() => saving.value = false)
}

/** 把当前分类下的题一次性组成试卷：AI 批量出题后逐题勾选太累，这也是「生成了用不上」的根源 */
const catDlg = ref(false)
const catCount = ref(0)
const catTotal = ref(100)
const catPass = ref(60)

function assembleByCategory() {
  const list = questions.value.filter((q) => (q.category || '') === qCat.value)
  if (!list.length) { ElMessage.warning('该分类下没有题目'); return }
  catCount.value = list.length
  catTotal.value = Math.max(100, list.length * 5)   // 默认每题 5 分，至少 100
  catPass.value = Math.round(catTotal.value * 0.6)
  catDlg.value = true
}

async function confirmCatAssemble() {
  const list = questions.value.filter((q) => (q.category || '') === qCat.value)
  if (!list.length) { ElMessage.warning('该分类下没有题目'); return }
  if (catPass.value > catTotal.value) { ElMessage.warning('及格分不能高于总分'); return }
  saving.value = true
  try {
    const { data: paper } = await adminCreatePaper({
      title: qCat.value + ' 试卷',
      description: '由题库分类自动组卷',
      passScore: catPass.value,
      durationMin: 60,
      // 先建草稿再装题，最后才发布（审查 r11：直接发布会让考生看到 0 题 0 分的空卷）
      status: 'DRAFT',
    })
    // 总分平均分到各题（余数补给前面的题）
    const base = Math.floor(catTotal.value / list.length)
    let rem = catTotal.value % list.length
    const items = list.map((q) => {
      const s = base + (rem > 0 ? 1 : 0)
      if (rem > 0) rem -= 1
      return { questionId: q.id, score: s }
    })
    try {
      await adminAssemble(paper.id, items)
      // 装题成功后再发布，避免中间态被学员看到空卷
      await adminUpdatePaper(paper.id, {
        title: paper.title, description: paper.description, passScore: catPass.value,
        durationMin: paper.durationMin, status: 'PUBLISHED',
        practiceEnabled: paper.practiceEnabled !== false, mockEnabled: !!paper.mockEnabled,
        totalScore: catTotal.value,
      })
    } catch (e2) {
      // 组卷失败要回滚空试卷（审查 r10 High）：否则留下 0 题 0 分的「已发布」卷，考生端可见
      await adminDeletePaper(paper.id).catch(() => {})
      throw e2
    }
    ElMessage.success(`已生成试卷《${paper.title}》：${items.length} 题 / ${catTotal.value} 分（及格 ${catPass.value}）`)
    catDlg.value = false
    loadP()
    tab.value = 'papers'
  } catch (e) {
    ElMessage.error(errMsg(e, '组卷失败'))
  } finally {
    saving.value = false
  }
}

const loadQ = () => {
  loadingQ.value = true
  adminQuestions(qCat.value || undefined)
    .then(r => { questions.value = r.data || r || [] })
    .catch(e => ElMessage.error(errMsg(e, '加载题库失败')))
    .finally(() => loadingQ.value = false)
}
const loadP = () => { loadingP.value = true; adminPapers().then(r => { papers.value = r.data || r || [] }).catch((e) => ElMessage.error(errMsg(e, '加载试卷失败'))).finally(() => loadingP.value = false) }

onMounted(async () => {
  loadQ()
  loadP()
  await loadSpaces()
  const qTab = String(route.query.tab || '')
  const qSid = route.query.shareId ? Number(route.query.shareId) : null
  const qDid = route.query.docId ? Number(route.query.docId) : null
  const qTopic = String(route.query.topic || '').trim()
  if (qTab === 'weak') {
    if (qSid) weakShareId.value = qSid
    tab.value = 'weak'
    loadWeak()
  }
  if (String(route.query.ai || '') === '1' && qSid) {
    aiForm.shareId = qSid
    aiForm.topic = qTopic
    aiDlg.value = true
    await onAiSpaceChange(qSid)
    if (qDid) aiForm.docIds = [qDid]
  }
})

// ---- AI 出题（带段落出处编号校验） ----
const aiSpaces = ref([])
const aiDocs = ref([])
const aiLoadingDocs = ref(false)
const aiDlg = ref(false)
const aiGenerating = ref(false)
const aiSaving = ref(false)
const aiModel = ref('')
const aiWarnings = ref([])
const aiCandidates = ref([])
const aiForm = reactive({ shareId: null, docIds: [], topic: '', count: 5, types: ['SINGLE', 'JUDGE'], difficulty: 0, category: '' })
const aiPickCount = computed(() => aiCandidates.value.filter((c) => c._pick).length)

async function loadSpaces() {
  if (aiSpaces.value.length) return
  try {
    const { data } = await listMyShares()
    aiSpaces.value = (data || []).filter((s) => s && s.id)
  } catch { aiSpaces.value = [] }
}
async function openAiGen() {
  aiDlg.value = true
  await loadSpaces()
  if (!aiForm.shareId && aiSpaces.value.length) {
    aiForm.shareId = aiSpaces.value[0].id
    onAiSpaceChange(aiForm.shareId)
  }
}
async function onAiSpaceChange(sid) {
  aiForm.docIds = []
  aiDocs.value = []
  if (!sid) return
  aiLoadingDocs.value = true
  try {
    const { data } = await listShareDocs(sid)
    aiDocs.value = (data || []).filter((d) => d && !d.inbox)
  } catch { aiDocs.value = [] }
  finally { aiLoadingDocs.value = false }
}
async function runAiGen() {
  aiGenerating.value = true
  aiWarnings.value = []
  aiCandidates.value = []
  aiModel.value = ''
  try {
    const { data } = await adminAiGenerateQuestions({
      topic: aiForm.topic.trim(),
      count: aiForm.count,
      types: aiForm.types,
      difficulty: aiForm.difficulty,
      category: aiForm.category.trim(),
      sourceType: 'DOC',
      shareId: aiForm.shareId,
      docIds: aiForm.docIds.length ? aiForm.docIds : undefined,
    })
    aiModel.value = data?.model || ''
    aiWarnings.value = data?.warnings || []
    aiCandidates.value = (data?.questions || []).map((q) => ({ ...q, _pick: true }))
    if (!aiCandidates.value.length) ElMessage.warning('没有生成可用题目，请换个主题或检查文档正文')
  } catch (e) {
    ElMessage.error(errMsg(e, 'AI 出题失败'))
  } finally {
    aiGenerating.value = false
  }
}
async function saveAiCandidates() {
  const picked = aiCandidates.value.filter((c) => c._pick)
  if (!picked.length) return
  aiSaving.value = true
  try {
    const items = picked.map((c) => ({
      question: {
        type: c.type,
        content: c.content,
        analysis: c.analysis,
        difficulty: c.difficulty || 3,
        category: aiForm.category.trim(),
        sourceShareId: c.sourceShareId ?? null,
        sourceDocId: c.sourceDocId ?? null,
        sourceQuote: c.sourceQuote ?? null,
        sourceDocUpdatedAt: c.sourceDocUpdatedAt ?? null,
      },
      options: (c.options || []).map((o) => ({ label: o.label, content: o.content, isCorrect: !!o.isCorrect })),
    }))
    await adminBatchCreateQuestions(items)
    ElMessage.success(`已保存 ${items.length} 道题目到题库`)
    aiDlg.value = false
    aiCandidates.value = []
    loadQ()
    if (tab.value === 'weak') loadWeak()
  } catch (e) {
    ElMessage.error(errMsg(e, '批量保存失败'))
  } finally {
    aiSaving.value = false
  }
}

// ---- 易错条款总表 ----
const weakShareId = ref(null)
const weakMinFive = ref(false)
const weakKeyword = ref('')
const weakOnlyOutdated = ref(false)
const weakOnlyHighWrong = ref(false)
const loadingW = ref(false)
const weakData = ref(null)
const weakFiltered = computed(() => !!(weakKeyword.value.trim() || weakOnlyOutdated.value || weakOnlyHighWrong.value))
const shownWeakItems = computed(() => {
  const raw = weakData.value?.items || []
  const kw = weakKeyword.value.trim().toLowerCase()
  return raw.filter((row) => {
    if (weakOnlyOutdated.value && !row.docOutdated) return false
    if (weakOnlyHighWrong.value && !(row.attempts > 0 && Number(row.wrongRate) >= 0.3)) return false
    if (kw) {
      const hay = [
        row.docTitle || '',
        row.sourceQuote || '',
        ...(row.questions || []).map((q) => q.content || ''),
      ].join('\n').toLowerCase()
      if (!hay.includes(kw)) return false
    }
    return true
  })
})
function resetWeakFilters() {
  weakKeyword.value = ''
  weakOnlyOutdated.value = false
  weakOnlyHighWrong.value = false
}
function editWeakQuestion(questionId) {
  if (!questionId) return
  openQuestion({ id: questionId })
}
const pctText = (r) => `${Math.round((Number(r) || 0) * 100)}%`
const rateType = (r, lowSample) => {
  if (lowSample) return 'info'
  const v = Number(r) || 0
  if (v >= 0.4) return 'danger'
  if (v >= 0.2) return 'warning'
  return 'success'
}
async function loadWeak() {
  loadingW.value = true
  try {
    const params = {}
    if (weakShareId.value) params.shareId = weakShareId.value
    if (weakMinFive.value) params.minAttempts = 5
    const { data } = await examWeakClauses(params)
    weakData.value = data || null
  } catch (e) {
    ElMessage.error(errMsg(e, '加载易错条款失败'))
  } finally {
    loadingW.value = false
  }
}

/** 导出易错条款 CSV（带 UTF-8 BOM 防 Excel 乱码，并防公式注入） */
function exportWeakCsv() {
  const rows = shownWeakItems.value
  if (!rows.length) return
  const cell = (v) => {
    let s = String(v ?? '').replace(/\r?\n/g, ' ')
    if (/^[=+\-@\t\r]/.test(s)) s = "'" + s
    return `"${s.replace(/"/g, '""')}"`
  }
  const head = ['来源文档', '原文条款摘录', '关联题数', '作答次数', '错误率', '样本状态', '高频误选', '高频误选内容', '文档改版提醒']
  const lines = [head.map(cell).join(',')]
  for (const r of rows) {
    lines.push([
      r.docTitle || '',
      r.sourceQuote || '',
      r.questionCount ?? 0,
      r.attempts ?? 0,
      r.attempts ? pctText(r.wrongRate) : '未作答',
      r.lowSample ? '样本不足(<5)' : '有效',
      r.topWrongAnswer ? `${r.topWrongAnswer}(${r.topWrongCount}次)` : '',
      r.topWrongText || '',
      r.docOutdated ? '原文已改版' : '最新',
    ].map(cell).join(','))
  }
  const blob = new Blob(['\ufeff' + lines.join('\r\n')], { type: 'text/csv;charset=utf-8;' })
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = `易错条款-${new Date().toISOString().slice(0, 10)}.csv`
  a.click()
  URL.revokeObjectURL(url)
}

/** 确认该条款修订未影响题目答案：刷新 sourceDocUpdatedAt 清除「原文已改版」提醒 */
const ackingKey = ref('')
async function ackClauseSource(row) {
  const ids = (row.questions || []).map((q) => q.questionId).filter(Boolean)
  if (!ids.length) return
  try {
    await ElMessageBox.confirm(
      `确认已核对《${row.docTitle}》修订内容，这 ${ids.length} 道题的题干与答案仍然有效？`,
      '标记已核对', { type: 'info', confirmButtonText: '确认已核对', cancelButtonText: '取消' },
    )
  } catch { return }
  const key = `${row.shareId}:${row.docId}:${row.sourceQuote}`
  ackingKey.value = key
  try {
    await adminAckQuestionSource(ids)
    ElMessage.success('已标记为已核对')
    loadWeak()
  } catch (e) {
    ElMessage.error(errMsg(e, '标记失败'))
  } finally { ackingKey.value = '' }
}

/** 一键组复训卷：自动筛出错误率≥30%（且已作答）的关联题，建草稿卷并跳到「试卷」页签 */
const retrainBusy = ref(false)
async function buildRetrainPaper() {
  const items = shownWeakItems.value
  const seen = new Set()
  const qIds = []
  for (const row of items) {
    for (const q of (row.questions || [])) {
      if (q.attempts > 0 && Number(q.wrongRate) >= 0.3 && !seen.has(q.questionId)) {
        seen.add(q.questionId)
        qIds.push(q.questionId)
      }
    }
  }
  if (!qIds.length) {
    ElMessage.info('当前列表中暂无错误率 ≥30% 的已作答题目')
    return
  }
  const today = new Date().toISOString().slice(0, 10)
  const title = `易错条款复训-${today}`
  try {
    await ElMessageBox.confirm(
      `将基于 ${qIds.length} 道错误率 ≥30% 的题目创建草稿试卷《${title}》（满分 100 分，及格 80 分）。`,
      '一键组复训卷', { type: 'info', confirmButtonText: '生成草稿卷', cancelButtonText: '取消' },
    )
  } catch { return }
  retrainBusy.value = true
  let createdPaperId = null
  try {
    const { data: paper } = await adminCreatePaper({
      title,
      description: '由「易错条款」表一键生成，发布前请核对分值与题干。',
      passScore: 80,
      durationMin: 0,
      status: 'DRAFT',
      practiceEnabled: true,
    })
    createdPaperId = paper.id
    const base = Math.floor(100 / qIds.length)
    let rem = 100 - base * qIds.length
    const assembled = qIds.map((qid, i) => ({
      questionId: qid,
      score: base + (rem-- > 0 ? 1 : 0),
      sortOrder: i,
    }))
    await adminAssemble(paper.id, assembled)
    ElMessage.success(`已生成复训草稿卷《${title}》（${qIds.length} 题）`)
    loadP()
    tab.value = 'papers'
  } catch (e) {
    if (createdPaperId) await adminDeletePaper(createdPaperId).catch(() => {})
    ElMessage.error(errMsg(e, '生成复训卷失败'))
  } finally { retrainBusy.value = false }
}

// ---- 题库 Excel 导入 ----
const importing = ref(false)
const importInput = ref(null)
const importDlg = ref(false)
const importResult = ref({ imported: 0, skipped: 0, failedCount: 0, failed: [] })

function pickImport() { importInput.value && importInput.value.click() }

async function doImport(e) {
  const file = e.target.files && e.target.files[0]
  e.target.value = ''       // 允许连续选同一个文件
  if (!file) return
  importing.value = true
  try {
    const { data } = await importQuestions(file)
    importResult.value = data || { imported: 0, failed: [] }
    importDlg.value = true
    if (importResult.value.imported) loadQ()
  } catch (err) {
    ElMessage.error(errMsg(err, '导入失败'))
  } finally {
    importing.value = false
  }
}

async function downloadTpl() {
  try {
    const { data } = await downloadQuestionsTemplate()
    const url = URL.createObjectURL(new Blob([data]))
    const a = document.createElement('a')
    a.href = url
    a.download = '题库导入模板.xlsx'
    a.click()
    URL.revokeObjectURL(url)
  } catch (e) {
    ElMessage.error(errMsg(e, '下载模板失败'))
  }
}

</script>

<style scoped>
.page { padding: 20px; max-width: 1000px; margin: 0 auto; }
.bar { margin-bottom: 12px; display: flex; gap: 10px; }
.score-set { margin-left: auto; display: flex; align-items: center; gap: 8px; }
.ss-lab { font-size: 12.5px; color: var(--el-text-color-secondary); }
.cat-form { display: flex; flex-direction: column; gap: 12px; }
.cf-row { display: flex; align-items: center; justify-content: space-between; font-size: 13.5px; color: var(--el-text-color-regular); }
.cf-row b { color: var(--el-text-color-primary); font-weight: 600; }
.cf-tip { font-size: 12px; color: var(--el-text-color-secondary); line-height: 1.5; }
.mock-hint { margin-left: auto; font-size: 12px; color: var(--el-text-color-secondary); }
.form-hint { margin-left: 10px; font-size: 12px; color: var(--el-text-color-secondary); }
.imp-sum { margin: 0 0 10px; font-size: 13.5px; color: var(--el-text-color-regular); }
.imp-bad { color: var(--el-color-danger); }
.imp-ok { margin: 6px 0 0; font-size: 13px; color: var(--el-color-success); }
.opts { display: flex; flex-direction: column; gap: 8px; }
.orow { display: flex; align-items: center; gap: 8px; }
.orow .lab { width: 22px; font-weight: 700; }
.oc { flex: 1; }
.sf { max-width: 240px; }
.count-hint { font-size: 12px; color: var(--el-text-color-secondary); margin-right: auto; }
.cat-sel { flex: none; }
.q-src-box { width: 100%; display: flex; flex-direction: column; gap: 6px; }
.q-src-pick { display: flex; gap: 8px; }
.q-src-top { display: flex; align-items: center; justify-content: space-between; }
.weak-bar { flex-wrap: wrap; align-items: center; }
.weak-bar :deep(.el-switch) { flex-shrink: 0; }
.weak-bar :deep(.el-switch__label) { white-space: nowrap; }
.weak-kpis { display: flex; flex-wrap: wrap; align-items: center; gap: 14px 18px; margin-bottom: 12px; padding: 12px 16px; border-radius: 10px; background: var(--el-fill-color-light); border: 1px solid var(--el-border-color-lighter); }
.wk-it { display: flex; flex-direction: column; gap: 2px; min-width: 78px; padding: 2px 6px; border-radius: 6px; transition: background-color .15s; }
.wk-it.clickable { cursor: pointer; }
.wk-it.clickable:hover { background: var(--el-fill-color); }
.wk-it.clickable.active { background: var(--el-color-primary-light-9); }
.wk-it b { font-size: 20px; color: var(--el-text-color-primary); }
.wk-it span { font-size: 12px; color: var(--el-text-color-secondary); }
.wk-it.warn b { color: var(--el-color-warning); }
.wk-filter-tip { margin-left: auto; font-size: 12.5px; color: var(--el-text-color-secondary); display: flex; align-items: center; gap: 6px; }
.wk-sub { font-size: 11.5px; color: var(--el-text-color-secondary); line-height: 1.4; }
.wk-warn { font-size: 11.5px; color: var(--el-color-warning); font-weight: 600; margin-top: 2px; }
.weak-exp { padding: 8px 18px; display: flex; flex-direction: column; gap: 8px; }
.we-row { display: flex; align-items: flex-start; gap: 8px; font-size: 12.5px; line-height: 1.5; }
.we-t { flex: 1; min-width: 0; white-space: normal; word-break: break-word; color: var(--el-text-color-primary); }
.we-s { color: var(--el-text-color-secondary); white-space: nowrap; }
.ai-grid { display: grid; grid-template-columns: 1fr 1fr; gap: 12px; }
.ai-grid3 { display: grid; grid-template-columns: auto auto 1fr; gap: 12px; }
.ai-act { display: flex; align-items: center; gap: 12px; margin-top: 4px; }
.ai-cands { margin-top: 12px; max-height: 360px; overflow-y: auto; display: flex; flex-direction: column; gap: 10px; }
.ai-cand { border: 1px solid var(--el-border-color-lighter); border-radius: 8px; padding: 10px 12px; }
.ac-hd { display: flex; align-items: center; flex-wrap: wrap; gap: 8px; margin-bottom: 6px; }
.ac-q { font-size: 13.5px; line-height: 1.6; color: var(--el-text-color-primary); }
.ac-opts { margin-top: 6px; display: flex; flex-wrap: wrap; gap: 4px 12px; font-size: 12.5px; color: var(--el-text-color-secondary); }
.ac-opts .ok { color: var(--el-color-success); font-weight: 600; }
.ac-quote { margin-top: 6px; padding: 6px 10px; border-left: 3px solid var(--el-color-success-light-5); background: var(--el-fill-color-light); border-radius: 4px; font-size: 12px; color: var(--el-text-color-regular); }
.ac-ana { margin-top: 4px; font-size: 12px; color: var(--el-text-color-secondary); }

/* ===== 响应式（统一断点 1024 / 640，只写布局与尺寸） ===== */
@media (max-width: 1024px) {
  .page { padding: 14px; }
  .bar { flex-wrap: wrap; }
  .orow { flex-wrap: wrap; }
  .oc { flex: 1 1 160px; min-width: 140px; }
  .el-tabs :deep(.el-table) { max-width: 100%; }
}
@media (max-width: 640px) {
  .page { padding: 12px; }
  .bar { gap: 8px; }
  .bar :deep(.el-button) { margin-left: 0; }
  .sf { max-width: 100%; }
  .opts { gap: 10px; }
  .orow { gap: 6px; }
  .orow .oc { flex: 1 1 100%; min-width: 0; }
  .ai-grid, .ai-grid3 { grid-template-columns: 1fr; }
  .wk-filter-tip { margin-left: 0; width: 100%; }
  .we-row { flex-wrap: wrap; }
}
</style>
