-- =====================================================================
-- V2 用户自建知识库支持
-- owner_id 为 NULL 表示管理员创建的共享知识库；
-- 非 NULL 表示用户私有知识库，仅所有者与管理员可管理。
-- =====================================================================

ALTER TABLE knowledge_bases
    ADD COLUMN owner_id BIGINT NULL COMMENT 'NULL=系统共享库；否则为用户自建库' AFTER id,
    ADD KEY idx_kb_owner (owner_id);
