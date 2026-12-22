CREATE TABLE IF NOT EXISTS room_participant (
    room_number VARCHAR(32) NOT NULL,
    participant_id VARCHAR(128) NOT NULL,
    display_name VARCHAR(128) NOT NULL,
    slot_number INT NOT NULL,
    cpu BOOLEAN NOT NULL DEFAULT FALSE,
    PRIMARY KEY (room_number, participant_id),
    UNIQUE (room_number, slot_number)
);

-- 試合状態（docs/game-api.md 6. 永続化契約）。version は更新成功ごとに1増える
-- status などの値の一覧は Java の enum で保証する（H2 2.4 では値の一覧の CHECK 制約が作成時の接続を参照し、別接続からの INSERT で失敗するため）
CREATE TABLE IF NOT EXISTS game (
    game_id VARCHAR(36) NOT NULL PRIMARY KEY,
    status VARCHAR(16) NOT NULL,
    game_month INT NOT NULL CHECK (game_month >= 1),
    current_player_number INT NOT NULL CHECK (current_player_number BETWEEN 0 AND 4),
    version BIGINT NOT NULL CHECK (version >= 0)
);

-- 参加者状態。turn_order は turnOrder 内の位置（0始まり）、login_name は人間参加者のログイン名（CPUはNULL）
-- player_number・turn_order の重複は GameRepository で防ぐ（一意制約を置くと、1行ずつ更新する途中で入れ替えが衝突するため）
CREATE TABLE IF NOT EXISTS game_player (
    game_id VARCHAR(36) NOT NULL,
    participant_id VARCHAR(36) NOT NULL,
    player_number INT NOT NULL CHECK (player_number BETWEEN 1 AND 4),
    turn_order INT NOT NULL CHECK (turn_order BETWEEN 0 AND 3),
    login_name VARCHAR(128),
    display_name VARCHAR(128) NOT NULL,
    square_id INT NOT NULL CHECK (square_id BETWEEN 1 AND 100),
    credits INT NOT NULL CHECK (credits >= 0),
    academic INT NOT NULL CHECK (academic BETWEEN 0 AND 100),
    connections INT NOT NULL CHECK (connections >= 0),
    money INT NOT NULL CHECK (money >= 0),
    cpu BOOLEAN NOT NULL,
    circle_member BOOLEAN NOT NULL,
    enrollment_status VARCHAR(16) NOT NULL,
    repeat_years INT NOT NULL CHECK (repeat_years >= 0),
    has_reached_goal BOOLEAN NOT NULL,
    first_goal_month INT NOT NULL CHECK (first_goal_month >= 0),
    graduation_rank INT NOT NULL CHECK (graduation_rank >= 0),
    worst BOOLEAN NOT NULL,
    last_assessment_month INT NOT NULL CHECK (last_assessment_month >= 0),
    -- 次の半期判定で受ける集中講義の科目数（人間が半期判定月の手番で選ぶ。判定後に0へ戻す）
    intensive_courses INT NOT NULL DEFAULT 0 CHECK (intensive_courses BETWEEN 0 AND 2),
    -- ハプニングによる「次の半期」だけの補正（合格率のポイント、過去問ありの科目数、合格科目の減少）。判定後に0へ戻す
    next_pass_rate_bonus INT NOT NULL DEFAULT 0,
    next_past_exams INT NOT NULL DEFAULT 0 CHECK (next_past_exams >= 0),
    next_drop_courses INT NOT NULL DEFAULT 0 CHECK (next_drop_courses >= 0),
    PRIMARY KEY (game_id, participant_id),
    FOREIGN KEY (game_id) REFERENCES game (game_id) ON DELETE CASCADE
);

-- 半期結果。科目ごとに1行
CREATE TABLE IF NOT EXISTS assessment_result (
    game_id VARCHAR(36) NOT NULL,
    participant_id VARCHAR(36) NOT NULL,
    assessment_month INT NOT NULL CHECK (assessment_month >= 1),
    subject_number INT NOT NULL CHECK (subject_number BETWEEN 1 AND 10),
    result VARCHAR(16) NOT NULL,
    earned_credits INT NOT NULL CHECK (earned_credits >= 0),
    PRIMARY KEY (game_id, participant_id, assessment_month, subject_number),
    FOREIGN KEY (game_id, participant_id) REFERENCES game_player (game_id, participant_id) ON DELETE CASCADE
);

-- 冪等性記録。requestId は利用者・エンドポイントをまたいで一意（再利用は409にするため）
CREATE TABLE IF NOT EXISTS request_record (
    request_id VARCHAR(128) NOT NULL PRIMARY KEY,
    username VARCHAR(128) NOT NULL,
    endpoint VARCHAR(256) NOT NULL,
    fingerprint VARCHAR(128) NOT NULL,
    http_status INT NOT NULL,
    response_body CHARACTER LARGE OBJECT NOT NULL,
    created_at TIMESTAMP NOT NULL
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_room_participant_participant_id
    ON room_participant (participant_id);

CREATE TABLE IF NOT EXISTS room_gate (
    room_number VARCHAR(32) NOT NULL PRIMARY KEY
);

CREATE TABLE IF NOT EXISTS room_game (
    room_number VARCHAR(32) NOT NULL PRIMARY KEY,
    game_id VARCHAR(36) NOT NULL UNIQUE,
    creator_id VARCHAR(128) NOT NULL,
    FOREIGN KEY (game_id) REFERENCES game (game_id)
);
