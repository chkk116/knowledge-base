-- 迁移 003：题目表 kb_question 增加来源文档与条款摘录字段
-- 背景：生产 ddl-auto=validate，需手动执行本脚本后再发版；所有列均为可空，兼容历史题目。
-- 用途：AI 按文档出题时通过段落编号回填真实出处与原文摘录，支撑「易错条款」表及原文改版提醒。
-- 执行：psql -h 127.0.0.1 -p 5433 -U <pguser> -d kb -f 003_question_source.sql

ALTER TABLE kb_question
    ADD COLUMN IF NOT EXISTS source_share_id BIGINT,
    ADD COLUMN IF NOT EXISTS source_doc_id BIGINT,
    ADD COLUMN IF NOT EXISTS source_quote TEXT,
    ADD COLUMN IF NOT EXISTS source_doc_updated_at TIMESTAMP;

CREATE INDEX IF NOT EXISTS idx_question_source_doc ON kb_question (source_share_id, source_doc_id);

COMMENT ON COLUMN kb_question.source_share_id IS '来源协作空间 id（可空）';
COMMENT ON COLUMN kb_question.source_doc_id IS '来源共享文档 id（可空）';
COMMENT ON COLUMN kb_question.source_quote IS '来源原文条款/段落摘录（可空）';
COMMENT ON COLUMN kb_question.source_doc_updated_at IS '绑定题目时的来源文档更新时间快照（可空）';
