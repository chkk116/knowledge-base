-- 登录设备 / 会话管理（N181）：每次登录签发令牌时记一条会话，可查看并下线指定设备
-- KB_DDL_AUTO=validate 的生产库需先执行本脚本，否则后端启动会报缺表
CREATE TABLE IF NOT EXISTS kb_login_session (
    id            BIGSERIAL PRIMARY KEY,
    user_id       BIGINT       NOT NULL,
    username      VARCHAR(64)  DEFAULT '',
    token_version BIGINT       NOT NULL DEFAULT 0,
    ip            VARCHAR(64),
    user_agent    VARCHAR(255),
    device        VARCHAR(128),
    created_at    TIMESTAMP    NOT NULL DEFAULT now(),
    last_active_at TIMESTAMP   NOT NULL DEFAULT now(),
    revoked       BOOLEAN      NOT NULL DEFAULT FALSE,
    revoked_at    TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_login_session_user ON kb_login_session (user_id);
CREATE INDEX IF NOT EXISTS idx_login_session_created ON kb_login_session (created_at);
