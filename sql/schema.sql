-- ============================================================
-- gamebug_triage 建表脚本（只含结构，不含数据）
-- 依据：User.java / Document.java / Admin.java / BugCategory.java / BugTicket.java
-- MyBatis-Plus 默认 map-underscore-to-camel-case=true，
-- 故字段名 = 实体属性驼峰转下划线。
-- 数据初始化见同目录 seed.sql（本脚本可重复执行，IF NOT EXISTS）。
-- ============================================================

CREATE DATABASE IF NOT EXISTS gamebug_triage
  DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
USE gamebug_triage;

-- 用户表（UserServiceImpl.findByUsername 只 select 这些列）
CREATE TABLE IF NOT EXISTS user (
  id          INT AUTO_INCREMENT PRIMARY KEY,
  username    VARCHAR(16)  NOT NULL COMMENT '注册时 @Pattern ^\S{5,16}$',
  password    VARCHAR(100) NOT NULL COMMENT 'BCrypt 密文，长度必须 >=60',
  nickname    VARCHAR(10)  NOT NULL DEFAULT '用户' COMMENT '@Pattern ^\S{1,10}$；注册接口不传，靠默认值',
  user_pic    VARCHAR(255) DEFAULT NULL COMMENT '头像 URL',
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_username (username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户表';

-- 文档表（知识库上传元数据；status: 0=处理中 1=成功 2=入库失败）
CREATE TABLE IF NOT EXISTS document (
  id              BIGINT AUTO_INCREMENT PRIMARY KEY,
  title           VARCHAR(255) NOT NULL,
  file_name       VARCHAR(255) NOT NULL,
  file_url        VARCHAR(512) NOT NULL COMMENT 'OSS 公网直链，交给 Python 下载',
  file_type       VARCHAR(20)  DEFAULT NULL COMMENT 'pdf/docx/md/txt',
  file_size       BIGINT       DEFAULT NULL,
  status          TINYINT      DEFAULT 0 COMMENT '0待处理 1成功 2失败',
  collection_name VARCHAR(64)  DEFAULT 'gamebug_kb' COMMENT '对应 Milvus collection',
  chunk_count     INT          DEFAULT NULL,
  create_time     DATETIME DEFAULT CURRENT_TIMESTAMP,
  update_time     DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  KEY idx_collection (collection_name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='知识库文档表';

-- ============================================================
-- GameBug-Triage 新增表
-- ============================================================

-- 管理员表
CREATE TABLE IF NOT EXISTS `admin` (
  `id`          BIGINT       NOT NULL AUTO_INCREMENT,
  `username`    VARCHAR(32)  NOT NULL COMMENT '管理员账号',
  `password`      VARCHAR(100) NOT NULL COMMENT 'BCrypt 密文',
  `name`        VARCHAR(32)  NOT NULL DEFAULT '管理员' COMMENT '显示名',
  `status`      TINYINT      NOT NULL DEFAULT 1 COMMENT '0=禁用 1=启用',
  `create_time` DATETIME     DEFAULT CURRENT_TIMESTAMP,
  `update_time` DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_admin_username` (`username`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='管理员表';

-- 分类体系表（26 个叶子 + OTHER）
CREATE TABLE IF NOT EXISTS `bug_category` (
  `id`                 BIGINT       NOT NULL AUTO_INCREMENT,
  `domain`             VARCHAR(32)  NOT NULL COMMENT 'CLIENT/NETWORK/GAMEPLAY/QUEST/PAYMENT/ACCOUNT/UI/SOCIAL/OTHER',
  `code`               VARCHAR(64)  NOT NULL COMMENT '稳定编码，如 CLIENT_CRASH',
  `name`               VARCHAR(64)  NOT NULL COMMENT '中文名',
  `definition`         TEXT         COMMENT '判定定义，进 prompt',
  `keywords`           VARCHAR(500) DEFAULT NULL COMMENT '关键词，逗号分隔',
  `positive_examples`  VARCHAR(500) DEFAULT NULL COMMENT '正例，分号分隔',
  `negative_examples`  VARCHAR(500) DEFAULT NULL COMMENT '易混反例，分号分隔',
  `sort_order`         INT          NOT NULL DEFAULT 0,
  `active`             TINYINT      NOT NULL DEFAULT 1 COMMENT '1=启用 0=停用（软删）',
  `create_time`        DATETIME     DEFAULT CURRENT_TIMESTAMP,
  `update_time`        DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_category_code` (`code`),
  KEY `idx_active_domain_sort` (`active`, `domain`, `sort_order`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Bug 分类体系';

-- 工单表
CREATE TABLE IF NOT EXISTS `bug_ticket` (
  `id`                   BIGINT       NOT NULL AUTO_INCREMENT,
  `ticket_no`            VARCHAR(64)  NOT NULL COMMENT '工单号，前端可见',
  `user_id`              INT          NOT NULL COMMENT '玩家 id，从 JWT 取',
  `title`                VARCHAR(255) NOT NULL,
  `content`              TEXT         NOT NULL,
  `platform`             VARCHAR(16)  DEFAULT NULL COMMENT 'Android/iOS/PC',
  `app_version`          VARCHAR(32)  DEFAULT NULL,
  `player_category_code` VARCHAR(64)  DEFAULT NULL COMMENT '玩家自报分类',
  `attachments_json`     TEXT         COMMENT '[{"name","url","type"}] 本地附件',
  `ai_category_code`     VARCHAR(64)  DEFAULT NULL COMMENT 'AI 建议分类',
  `ai_category_name`     VARCHAR(64)  DEFAULT NULL COMMENT 'AI 建议分类名快照',
  `ai_confidence`        DECIMAL(5,4) DEFAULT NULL COMMENT '0~1',
  `taxonomy_version`     INT          DEFAULT NULL COMMENT '分诊时分类体系版本',
  `ai_reason`            TEXT         COMMENT '给管理员看的解释',
  `candidates_json`      TEXT         COMMENT 'Top-3 候选及分数',
  `evidence_json`        TEXT         COMMENT '相似案例证据',
  `degraded`             TINYINT      NOT NULL DEFAULT 0 COMMENT '0=正常 1=降级',
  `status`               VARCHAR(24)  NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/PENDING_REVIEW/CONFIRMED',
  `review_priority`      VARCHAR(8)   DEFAULT NULL COMMENT 'HIGH/NORMAL/LOW',
  `final_category_code`  VARCHAR(64)  DEFAULT NULL COMMENT '管理员最终分类',
  `confirmed_by`         BIGINT       DEFAULT NULL COMMENT '确认人 admin.id',
  `confirmed_at`         DATETIME     DEFAULT NULL,
  `admin_note`           VARCHAR(500) DEFAULT NULL,
  `create_time`          DATETIME     DEFAULT CURRENT_TIMESTAMP,
  `update_time`          DATETIME     DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_ticket_no` (`ticket_no`),
  KEY `idx_status_priority_time` (`status`, `review_priority`, `create_time`),
  KEY `idx_user_id` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Bug 工单';
