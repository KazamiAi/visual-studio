CREATE TABLE IF NOT EXISTS studio_state (
  id BIGINT PRIMARY KEY,
  character_json TEXT NOT NULL,
  appearance_json TEXT NOT NULL,
  voice_json TEXT NOT NULL,
  published_voice_id BIGINT NULL
) CHARACTER SET utf8mb4;

CREATE TABLE IF NOT EXISTS voice_revision (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  voice_json TEXT NOT NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
) CHARACTER SET utf8mb4;


CREATE TABLE IF NOT EXISTS character_design (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  character_json TEXT NOT NULL,
  portrait_json TEXT NOT NULL,
  completed BOOLEAN NOT NULL DEFAULT FALSE,
  starter_portrait BOOLEAN NOT NULL DEFAULT FALSE,
  revision INT NOT NULL DEFAULT 1,
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
) CHARACTER SET utf8mb4;

CREATE TABLE IF NOT EXISTS studio_design_selection (
  studio_id BIGINT PRIMARY KEY,
  design_id BIGINT NOT NULL,
  revision INT NOT NULL,
  CONSTRAINT fk_selected_design FOREIGN KEY (design_id) REFERENCES character_design(id)
) CHARACTER SET utf8mb4;

CREATE TABLE IF NOT EXISTS voice_library (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  name VARCHAR(64) NOT NULL,
  voice_json TEXT NOT NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  CONSTRAINT uq_library_voice_name UNIQUE (name)
) CHARACTER SET utf8mb4;

CREATE TABLE IF NOT EXISTS character_design_voice (
  design_id BIGINT PRIMARY KEY,
  voice_id BIGINT NOT NULL,
  CONSTRAINT fk_design_voice_design FOREIGN KEY (design_id) REFERENCES character_design(id),
  CONSTRAINT fk_design_voice_asset FOREIGN KEY (voice_id) REFERENCES voice_library(id)
) CHARACTER SET utf8mb4;
