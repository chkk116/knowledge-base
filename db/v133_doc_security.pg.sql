-- 共享文档安全属性：禁止复制 / 防截屏录屏 / 个人水印 / 禁止导出与外部打开
-- KB_DDL_AUTO=validate 的生产库需先执行本脚本，否则启动会报缺列
ALTER TABLE kb_shared_document ADD COLUMN IF NOT EXISTS no_copy BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE kb_shared_document ADD COLUMN IF NOT EXISTS no_capture BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE kb_shared_document ADD COLUMN IF NOT EXISTS watermark BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE kb_shared_document ADD COLUMN IF NOT EXISTS no_export BOOLEAN NOT NULL DEFAULT FALSE;
