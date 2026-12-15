CREATE TABLE IF NOT EXISTS investigations (
    id INTEGER AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(255) NOT NULL,
    status VARCHAR(10) NOT NULL,
    warnings LONGTEXT NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE IF NOT EXISTS incidents (
    case_id INTEGER NOT NULL,
    FOREIGN KEY (case_id) REFERENCES investigations(id) ON DELETE CASCADE,
    incident_no INTEGER NOT NULL,
    user_name VARCHAR(255) NOT NULL,
    host_name VARCHAR(255) NOT NULL,
    start_time VARCHAR(255) NOT NULL,
    end_time VARCHAR(255) NOT NULL,
    priority VARCHAR(10) NOT NULL,
    PRIMARY KEY (case_id, incident_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE IF NOT EXISTS log_events (
    case_id INTEGER NOT NULL,
    FOREIGN KEY (case_id) REFERENCES investigations(id) ON DELETE CASCADE,
    position_no INTEGER NOT NULL,
    event_time VARCHAR(255) NOT NULL,
    user_name VARCHAR(255) NOT NULL,
    host_name VARCHAR(255) NOT NULL,
    action_name VARCHAR(255) NOT NULL,
    detail LONGTEXT NOT NULL,
    source_file VARCHAR(255) NOT NULL,
    source_line INTEGER NOT NULL,
    finding LONGTEXT NOT NULL,
    incident_no INTEGER,
    PRIMARY KEY (case_id, position_no),
    FOREIGN KEY (case_id, incident_no) REFERENCES incidents(case_id, incident_no) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE IF NOT EXISTS audit_logs (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  stamp VARCHAR(255) NOT NULL, actor VARCHAR(255) NOT NULL, action VARCHAR(255) NOT NULL, detail LONGTEXT NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
CREATE TABLE IF NOT EXISTS blocked_ips (
  ip VARCHAR(255) PRIMARY KEY, reason VARCHAR(255) NOT NULL, added VARCHAR(255) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
CREATE TABLE IF NOT EXISTS evidence_context (
  case_id INTEGER NOT NULL, position_no INTEGER NOT NULL, note LONGTEXT NOT NULL,
  PRIMARY KEY(case_id, position_no),
  FOREIGN KEY(case_id, position_no) REFERENCES log_events(case_id, position_no) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
CREATE TABLE IF NOT EXISTS reviewed_alerts (
  case_id INTEGER NOT NULL, position_no INTEGER NOT NULL,
  PRIMARY KEY(case_id, position_no),
  FOREIGN KEY(case_id, position_no) REFERENCES log_events(case_id, position_no) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
CREATE TABLE IF NOT EXISTS account_roles (
  user_name VARCHAR(255) PRIMARY KEY, role_name VARCHAR(255) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE IF NOT EXISTS event_status (
    case_id INTEGER NOT NULL, position_no INTEGER NOT NULL, state VARCHAR(20) NOT NULL,
    PRIMARY KEY(case_id, position_no),
    FOREIGN KEY(case_id, position_no) REFERENCES log_events(case_id, position_no) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
CREATE TABLE IF NOT EXISTS event_sequence (
    case_id INTEGER PRIMARY KEY,
    FOREIGN KEY (case_id) REFERENCES investigations(id) ON DELETE CASCADE,
    last_position INTEGER NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE IF NOT EXISTS app_users (
    user_id VARCHAR(40) PRIMARY KEY, salt VARCHAR(64) NOT NULL, password_hash VARCHAR(128) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
CREATE TABLE IF NOT EXISTS case_owners (
    case_id INTEGER PRIMARY KEY, user_id VARCHAR(40) NOT NULL, login_case INTEGER,
    FOREIGN KEY(case_id) REFERENCES investigations(id) ON DELETE CASCADE,
    FOREIGN KEY(user_id) REFERENCES app_users(user_id),
    UNIQUE(user_id, login_case)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE IF NOT EXISTS administrators (
    slot INTEGER PRIMARY KEY, user_id VARCHAR(40) NOT NULL UNIQUE,
    FOREIGN KEY (user_id) REFERENCES app_users(user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
CREATE TABLE IF NOT EXISTS security_alerts (
    case_id INTEGER NOT NULL, position_no INTEGER NOT NULL,
    state VARCHAR(20) NOT NULL, changed_by VARCHAR(40), changed_at VARCHAR(30),
    PRIMARY KEY(case_id,position_no),
    FOREIGN KEY(case_id,position_no) REFERENCES log_events(case_id,position_no) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
CREATE TABLE IF NOT EXISTS login_blocks (
    ip VARCHAR(45) PRIMARY KEY, expires_at BIGINT NOT NULL,
    blocked_by VARCHAR(40) NOT NULL, reason VARCHAR(240) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
CREATE TABLE IF NOT EXISTS alert_members (
    case_id INTEGER NOT NULL, position_no INTEGER NOT NULL, alert_no INTEGER NOT NULL,
    PRIMARY KEY(case_id,position_no),
    FOREIGN KEY(case_id,position_no) REFERENCES log_events(case_id,position_no) ON DELETE CASCADE,
    FOREIGN KEY(case_id,alert_no) REFERENCES security_alerts(case_id,position_no) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
CREATE TABLE IF NOT EXISTS alert_migrations (
    version_no INTEGER PRIMARY KEY
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;
