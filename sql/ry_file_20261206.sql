SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS sys_file (
  file_id BIGINT NOT NULL AUTO_INCREMENT COMMENT 'File ID',
  primary_biz VARCHAR(64) NOT NULL COMMENT 'First-level business code',
  secondary_biz VARCHAR(64) NOT NULL COMMENT 'Second-level business code',
  biz_id VARCHAR(128) DEFAULT NULL COMMENT 'Business record ID',
  original_name VARCHAR(255) NOT NULL COMMENT 'Original file name',
  file_name VARCHAR(255) NOT NULL COMMENT 'Stored object name',
  bucket_name VARCHAR(128) NOT NULL COMMENT 'MinIO bucket',
  object_name VARCHAR(512) NOT NULL COMMENT 'MinIO object key',
  file_size BIGINT NOT NULL COMMENT 'File size in bytes',
  file_suffix VARCHAR(32) DEFAULT '' COMMENT 'File extension without dot',
  content_type VARCHAR(128) DEFAULT 'application/octet-stream' COMMENT 'MIME type',
  etag VARCHAR(128) DEFAULT NULL COMMENT 'MinIO ETag',
  file_hash VARCHAR(128) DEFAULT NULL COMMENT 'Optional client supplied hash',
  preview_url VARCHAR(1024) DEFAULT NULL COMMENT 'Preview endpoint',
  download_url VARCHAR(1024) DEFAULT NULL COMMENT 'Download endpoint',
  storage_type VARCHAR(16) NOT NULL DEFAULT 'MINIO' COMMENT 'Storage provider',
  upload_type VARCHAR(16) NOT NULL DEFAULT 'NORMAL' COMMENT 'NORMAL or CHUNKED',
  status CHAR(1) NOT NULL DEFAULT '0' COMMENT '0 active, 1 pending object deletion, 2 object deleted',
  del_flag CHAR(1) NOT NULL DEFAULT '0' COMMENT '0 active, 2 deleted',
  create_by VARCHAR(64) DEFAULT '' COMMENT 'Creator',
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP COMMENT 'Created at',
  update_time DATETIME DEFAULT NULL COMMENT 'Updated at',
  remark VARCHAR(500) DEFAULT NULL COMMENT 'Remark',
  PRIMARY KEY (file_id),
  UNIQUE KEY uk_sys_file_object (bucket_name, object_name),
  KEY idx_sys_file_biz (primary_biz, secondary_biz, biz_id, del_flag),
  KEY idx_sys_file_create_time (create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='File metadata';

CREATE TABLE IF NOT EXISTS sys_file_upload (
  upload_id VARCHAR(64) NOT NULL COMMENT 'Resumable upload ID',
  primary_biz VARCHAR(64) NOT NULL,
  secondary_biz VARCHAR(64) NOT NULL,
  biz_id VARCHAR(128) DEFAULT NULL,
  original_name VARCHAR(255) NOT NULL,
  bucket_name VARCHAR(128) NOT NULL,
  object_name VARCHAR(512) NOT NULL,
  file_size BIGINT NOT NULL,
  file_suffix VARCHAR(32) DEFAULT '',
  content_type VARCHAR(128) DEFAULT 'application/octet-stream',
  file_hash VARCHAR(128) DEFAULT NULL,
  chunk_size BIGINT NOT NULL,
  total_chunks INT NOT NULL,
  uploaded_chunks INT NOT NULL DEFAULT 0,
  uploaded_size BIGINT NOT NULL DEFAULT 0,
  status VARCHAR(16) NOT NULL DEFAULT 'UPLOADING' COMMENT 'UPLOADING or COMPLETED',
  file_id BIGINT DEFAULT NULL COMMENT 'Completed file ID for idempotent completion',
  create_by VARCHAR(64) DEFAULT '',
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  expire_time DATETIME NOT NULL,
  PRIMARY KEY (upload_id),
  KEY idx_sys_file_upload_expire (status, expire_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Resumable upload sessions';

CREATE TABLE IF NOT EXISTS sys_file_upload_part (
  upload_id VARCHAR(64) NOT NULL,
  part_number INT NOT NULL,
  object_name VARCHAR(512) NOT NULL,
  part_size BIGINT NOT NULL,
  etag VARCHAR(128) DEFAULT NULL,
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (upload_id, part_number),
  CONSTRAINT fk_sys_file_upload_part_session FOREIGN KEY (upload_id)
    REFERENCES sys_file_upload (upload_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Uploaded chunks';
