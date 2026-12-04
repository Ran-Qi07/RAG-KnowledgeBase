-- =====================================================================
-- V1 初始化表结构
-- 说明：MySQL 是业务事实来源；登录 Session 存 Redis，历史消息永久存本库。
-- 字符集统一 utf8mb4，引擎 InnoDB。
-- =====================================================================

-- 用户表：role 仅 ADMIN/USER 两种；must_change_password 用于初始管理员强制改密
CREATE TABLE users (
    id                   BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    username             VARCHAR(64)  NOT NULL COMMENT '登录名，唯一',
    password             VARCHAR(100) NOT NULL COMMENT 'Argon2id 哈希，绝不存明文',
    nickname             VARCHAR(64)  DEFAULT NULL COMMENT '显示名',
    role                 VARCHAR(16)  NOT NULL DEFAULT 'USER' COMMENT 'ADMIN / USER',
    status               VARCHAR(16)  NOT NULL DEFAULT 'ENABLED' COMMENT 'ENABLED / DISABLED',
    must_change_password TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '下次登录是否强制修改密码',
    created_at           DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at           DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_users_username (username)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='用户';

-- 会话表：归属于某个用户；knowledge_base_id 表示本会话检索哪个知识库
CREATE TABLE conversations (
    id                BIGINT      NOT NULL AUTO_INCREMENT,
    user_id           BIGINT      NOT NULL COMMENT '所属用户，查询必须带此条件防越权',
    knowledge_base_id BIGINT      DEFAULT NULL COMMENT '绑定的知识库',
    title             VARCHAR(128) NOT NULL DEFAULT '新会话',
    archived          TINYINT(1)  NOT NULL DEFAULT 0 COMMENT '是否归档',
    created_at        DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at        DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_conversations_user (user_id, updated_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='用户会话';

-- 消息表：用户问题与模型回答；status 标记回答是否完整
CREATE TABLE messages (
    id                BIGINT      NOT NULL AUTO_INCREMENT,
    conversation_id   BIGINT      NOT NULL,
    role              VARCHAR(16) NOT NULL COMMENT 'USER / ASSISTANT',
    content           MEDIUMTEXT  COMMENT '消息正文',
    status            VARCHAR(16) NOT NULL DEFAULT 'COMPLETED' COMMENT 'COMPLETED / PARTIAL / FAILED',
    prompt_tokens     INT         DEFAULT NULL COMMENT '输入 token 数',
    completion_tokens INT         DEFAULT NULL COMMENT '输出 token 数',
    created_at        DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_messages_conversation (conversation_id, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='会话消息';

-- 引用表：一条助手消息引用了哪些知识片段（含定位信息快照，历史可回看）
CREATE TABLE message_citations (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    message_id    BIGINT       NOT NULL,
    ref_index     INT          NOT NULL COMMENT '回答中的引用编号 [n]',
    chunk_id      VARCHAR(64)  NOT NULL COMMENT 'Elasticsearch 中的片段 ID',
    document_id   BIGINT       DEFAULT NULL,
    document_name VARCHAR(255) DEFAULT NULL,
    page_no       INT          DEFAULT NULL COMMENT '页码',
    section       VARCHAR(255) DEFAULT NULL COMMENT '章节标题',
    snippet       TEXT         COMMENT '引用片段原文',
    cited         TINYINT(1)   NOT NULL DEFAULT 1 COMMENT '1=回答实际引用 0=仅检索到',
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_citations_message (message_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='回答引用';

-- 知识库表
CREATE TABLE knowledge_bases (
    id               BIGINT       NOT NULL AUTO_INCREMENT,
    name             VARCHAR(128) NOT NULL,
    description      VARCHAR(512) DEFAULT NULL,
    status           VARCHAR(16)  NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT / PUBLISHED / DISABLED',
    vector_top_k     INT          NOT NULL DEFAULT 20,
    bm25_top_k       INT          NOT NULL DEFAULT 20,
    rerank_top_n     INT          NOT NULL DEFAULT 8,
    score_threshold  DOUBLE       NOT NULL DEFAULT 0 COMMENT '重排分数阈值，低于则视为无依据',
    index_version    INT          NOT NULL DEFAULT 1 COMMENT '索引版本，重建索引时 +1',
    created_at       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='知识库';

-- 文档表：原始文件元数据与处理状态
CREATE TABLE documents (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    kb_id         BIGINT       NOT NULL,
    file_name     VARCHAR(255) NOT NULL COMMENT '原始文件名',
    file_type     VARCHAR(16)  NOT NULL COMMENT 'pdf/docx/xlsx/pptx/txt/md/html',
    file_size     BIGINT       NOT NULL,
    storage_path  VARCHAR(512) NOT NULL COMMENT '存储相对路径',
    file_hash     VARCHAR(64)  NOT NULL COMMENT 'SHA-256，用于去重',
    status        VARCHAR(16)  NOT NULL DEFAULT 'PENDING'
        COMMENT 'PENDING/PARSING/CHUNKING/EMBEDDING/INDEXING/COMPLETED/FAILED/DELETED',
    fail_reason   VARCHAR(1024) DEFAULT NULL,
    chunk_count   INT          NOT NULL DEFAULT 0,
    version       INT          NOT NULL DEFAULT 1 COMMENT '文档版本，重建时 +1',
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_documents_kb (kb_id, status),
    UNIQUE KEY uk_documents_hash (kb_id, file_hash, version)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='知识库文档';

-- 文档片段表：原文与定位信息（MySQL 存原文，ES 存检索索引）
CREATE TABLE document_chunks (
    id          BIGINT      NOT NULL AUTO_INCREMENT,
    chunk_id    VARCHAR(64) NOT NULL COMMENT '全局唯一片段 ID，与 ES 一致',
    document_id BIGINT      NOT NULL,
    kb_id       BIGINT      NOT NULL,
    chunk_index INT         NOT NULL COMMENT '文档内序号',
    content     TEXT        NOT NULL,
    page_no     INT         DEFAULT NULL,
    section     VARCHAR(255) DEFAULT NULL,
    created_at  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_chunks_chunk_id (chunk_id),
    KEY idx_chunks_document (document_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='文档片段';

-- 处理任务表：记录每次文档处理的任务状态与重试
CREATE TABLE ingestion_jobs (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    task_id     VARCHAR(64)  NOT NULL COMMENT '全局唯一任务 ID，幂等键',
    document_id BIGINT       NOT NULL,
    status      VARCHAR(16)  NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/RUNNING/COMPLETED/FAILED',
    retry_count INT          NOT NULL DEFAULT 0,
    fail_reason VARCHAR(1024) DEFAULT NULL,
    created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_jobs_task (task_id),
    KEY idx_jobs_document (document_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='文档处理任务';

-- Outbox 表：与业务同事务写入，后台发布器投递到 Redis Streams
CREATE TABLE ingestion_outbox (
    id           BIGINT       NOT NULL AUTO_INCREMENT,
    event_type   VARCHAR(64)  NOT NULL COMMENT 'ingestion.requested / document.delete.requested',
    payload      TEXT         NOT NULL COMMENT 'JSON 事件内容',
    status       VARCHAR(16)  NOT NULL DEFAULT 'NEW' COMMENT 'NEW / SENT',
    created_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    sent_at      DATETIME     DEFAULT NULL,
    PRIMARY KEY (id),
    KEY idx_outbox_status (status, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='任务事件外发箱';

-- 回答反馈表
CREATE TABLE answer_feedback (
    id         BIGINT      NOT NULL AUTO_INCREMENT,
    message_id BIGINT      NOT NULL,
    user_id    BIGINT      NOT NULL,
    score      TINYINT     NOT NULL COMMENT '1=赞 -1=踩',
    comment    VARCHAR(512) DEFAULT NULL,
    created_at DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_feedback_msg_user (message_id, user_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='回答反馈';

-- 审计日志表
CREATE TABLE audit_logs (
    id         BIGINT       NOT NULL AUTO_INCREMENT,
    user_id    BIGINT       DEFAULT NULL,
    username   VARCHAR(64)  DEFAULT NULL,
    action     VARCHAR(64)  NOT NULL COMMENT '如 LOGIN / KB_CREATE / DOC_DELETE',
    detail     VARCHAR(1024) DEFAULT NULL,
    ip         VARCHAR(64)  DEFAULT NULL,
    created_at DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_audit_user (user_id, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT ='操作审计';
