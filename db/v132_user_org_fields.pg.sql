-- 组织架构增强：用户补职位 / 工号 / 是否自动创建个人空间
-- KB_DDL_AUTO=validate 的生产库需先执行本脚本，否则启动会报缺列
ALTER TABLE kb_user ADD COLUMN IF NOT EXISTS position VARCHAR(100);
ALTER TABLE kb_user ADD COLUMN IF NOT EXISTS employee_no VARCHAR(50);
ALTER TABLE kb_user ADD COLUMN IF NOT EXISTS personal_space_enabled BOOLEAN DEFAULT TRUE;
