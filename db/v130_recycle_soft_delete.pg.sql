-- 回收站改造：共享空间与试卷改为软删（2026-12-06）
-- ⚠️ 生产 KB_DDL_AUTO=validate：先跑这份 SQL 补列，再发 jar，否则启动时报缺列。
-- 两列都允许 NULL：NULL = 不在回收站，旧数据天然满足，行为与改造前一致。
ALTER TABLE kb_doc_share ADD COLUMN IF NOT EXISTS deleted_at TIMESTAMP;
ALTER TABLE kb_exam_paper ADD COLUMN IF NOT EXISTS deleted_at TIMESTAMP;

-- 回收站列表按删除时间倒序、清理任务按 deleted_at 早于 cutoff 扫描
CREATE INDEX IF NOT EXISTS idx_doc_share_deleted_at ON kb_doc_share (deleted_at);
CREATE INDEX IF NOT EXISTS idx_exam_paper_deleted_at ON kb_exam_paper (deleted_at);
