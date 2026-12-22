-- 盤面マスタ。表示座標・名称・種別を BoardSquareMapper から読み込む
CREATE TABLE IF NOT EXISTS board_square (
    id INT NOT NULL PRIMARY KEY CHECK (id BETWEEN 1 AND 100),
    x INT NOT NULL,
    y INT NOT NULL,
    name VARCHAR(64) NOT NULL,
    type VARCHAR(16) NOT NULL
);

MERGE INTO board_square (id, x, y, name, type) KEY (id) VALUES
    (1, 75, 780, '入学', 'START'),
    (2, 190, 780, 'サークル', 'CLUB'),
    (3, 305, 780, '講義', 'STUDY'),
    (4, 420, 780, 'サークル', 'CLUB'),
    (5, 535, 780, 'バイト', 'WORK'),
    (6, 650, 780, '講義', 'STUDY'),
    (7, 765, 780, 'バイト', 'WORK'),
    (8, 880, 780, 'サークル', 'CLUB'),
    (9, 995, 780, '講義', 'STUDY'),
    (10, 1110, 780, '大学祭', 'EVENT'),
    (11, 1110, 702, 'バイト', 'WORK'),
    (12, 995, 702, '講義', 'STUDY'),
    (13, 880, 702, 'バイト', 'WORK'),
    (14, 765, 702, 'サークル', 'CLUB'),
    (15, 650, 702, '講義', 'STUDY'),
    (16, 535, 702, 'サークル', 'CLUB'),
    (17, 420, 702, 'バイト', 'WORK'),
    (18, 305, 702, '講義', 'STUDY'),
    (19, 190, 702, 'バイト', 'WORK'),
    (20, 75, 702, '大学祭', 'EVENT'),
    (21, 75, 624, '講義', 'STUDY'),
    (22, 190, 624, 'サークル', 'CLUB'),
    (23, 305, 624, 'バイト', 'WORK'),
    (24, 420, 624, '講義', 'STUDY'),
    (25, 535, 624, '進級試験', 'EXAM'),
    (26, 650, 624, 'サークル', 'CLUB'),
    (27, 765, 624, '講義', 'STUDY'),
    (28, 880, 624, 'サークル', 'CLUB'),
    (29, 995, 624, 'バイト', 'WORK'),
    (30, 1110, 624, '大学祭', 'EVENT'),
    (31, 1110, 546, 'バイト', 'WORK'),
    (32, 995, 546, 'サークル', 'CLUB'),
    (33, 880, 546, '講義', 'STUDY'),
    (34, 765, 546, 'サークル', 'CLUB'),
    (35, 650, 546, 'バイト', 'WORK'),
    (36, 535, 546, '講義', 'STUDY'),
    (37, 420, 546, 'バイト', 'WORK'),
    (38, 305, 546, 'サークル', 'CLUB'),
    (39, 190, 546, '講義', 'STUDY'),
    (40, 75, 546, '大学祭', 'EVENT'),
    (41, 75, 468, 'バイト', 'WORK'),
    (42, 190, 468, '講義', 'STUDY'),
    (43, 305, 468, 'バイト', 'WORK'),
    (44, 420, 468, 'サークル', 'CLUB'),
    (45, 535, 468, '講義', 'STUDY'),
    (46, 650, 468, 'サークル', 'CLUB'),
    (47, 765, 468, 'バイト', 'WORK'),
    (48, 880, 468, '講義', 'STUDY'),
    (49, 995, 468, 'バイト', 'WORK'),
    (50, 1110, 468, '進級試験', 'EXAM'),
    (51, 1110, 390, '講義', 'STUDY'),
    (52, 995, 390, 'サークル', 'CLUB'),
    (53, 880, 390, 'バイト', 'WORK'),
    (54, 765, 390, '講義', 'STUDY'),
    (55, 650, 390, 'バイト', 'WORK'),
    (56, 535, 390, 'サークル', 'CLUB'),
    (57, 420, 390, '講義', 'STUDY'),
    (58, 305, 390, 'サークル', 'CLUB'),
    (59, 190, 390, 'バイト', 'WORK'),
    (60, 75, 390, '大学祭', 'EVENT'),
    (61, 75, 312, 'バイト', 'WORK'),
    (62, 190, 312, 'サークル', 'CLUB'),
    (63, 305, 312, '講義', 'STUDY'),
    (64, 420, 312, 'サークル', 'CLUB'),
    (65, 535, 312, 'バイト', 'WORK'),
    (66, 650, 312, '講義', 'STUDY'),
    (67, 765, 312, 'バイト', 'WORK'),
    (68, 880, 312, 'サークル', 'CLUB'),
    (69, 995, 312, '講義', 'STUDY'),
    (70, 1110, 312, '大学祭', 'EVENT'),
    (71, 1110, 234, 'バイト', 'WORK'),
    (72, 995, 234, '講義', 'STUDY'),
    (73, 880, 234, 'バイト', 'WORK'),
    (74, 765, 234, 'サークル', 'CLUB'),
    (75, 650, 234, '進級試験', 'EXAM'),
    (76, 535, 234, 'サークル', 'CLUB'),
    (77, 420, 234, 'バイト', 'WORK'),
    (78, 305, 234, '講義', 'STUDY'),
    (79, 190, 234, 'バイト', 'WORK'),
    (80, 75, 234, '大学祭', 'EVENT'),
    (81, 75, 156, '講義', 'STUDY'),
    (82, 190, 156, 'サークル', 'CLUB'),
    (83, 305, 156, 'バイト', 'WORK'),
    (84, 420, 156, '講義', 'STUDY'),
    (85, 535, 156, 'バイト', 'WORK'),
    (86, 650, 156, 'サークル', 'CLUB'),
    (87, 765, 156, '講義', 'STUDY'),
    (88, 880, 156, 'サークル', 'CLUB'),
    (89, 995, 156, 'バイト', 'WORK'),
    (90, 1110, 156, '大学祭', 'EVENT'),
    (91, 1110, 78, 'バイト', 'WORK'),
    (92, 995, 78, 'サークル', 'CLUB'),
    (93, 880, 78, '講義', 'STUDY'),
    (94, 765, 78, 'サークル', 'CLUB'),
    (95, 650, 78, 'バイト', 'WORK'),
    (96, 535, 78, '講義', 'STUDY'),
    (97, 420, 78, 'バイト', 'WORK'),
    (98, 305, 78, 'サークル', 'CLUB'),
    (99, 190, 78, '講義', 'STUDY'),
    (100, 75, 78, '卒業', 'GOAL');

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
