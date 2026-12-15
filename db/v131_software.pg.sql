-- 软件库（应用分发）：管理端上传安装包，用户端浏览下载
CREATE TABLE IF NOT EXISTS kb_software (
    id            BIGSERIAL PRIMARY KEY,
    name          VARCHAR(120) NOT NULL,
    summary       VARCHAR(500),
    description   TEXT,
    category      VARCHAR(64)  DEFAULT '常用工具',
    platform      VARCHAR(16)  NOT NULL DEFAULT 'ANDROID',
    version_name  VARCHAR(40),
    version_code  INTEGER      DEFAULT 1,
    file_url      VARCHAR(1000),
    file_size     BIGINT       DEFAULT 0,
    checksum      VARCHAR(128),
    icon_url      VARCHAR(1000),
    publisher     VARCHAR(120),
    enabled       BOOLEAN      DEFAULT TRUE,
    sort_order    INTEGER      DEFAULT 0,
    download_count BIGINT      DEFAULT 0,
    created_at    TIMESTAMP    DEFAULT now(),
    updated_at    TIMESTAMP    DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_kb_software_enabled ON kb_software (enabled, sort_order DESC, updated_at DESC);
