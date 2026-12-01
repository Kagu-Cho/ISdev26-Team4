package oit.is.team7.isdev26team4.room;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface RoomRepository {

  record RoomParticipant(String roomNumber, String participantId, String displayName, int slotNumber, boolean cpu) {
  }

  record RoomGame(String roomNumber, String gameId, String creatorId) {
  }

  @Select("SELECT COUNT(*) FROM room_participant WHERE room_number = #{roomNumber}")
  int countParticipants(@Param("roomNumber") String roomNumber);

  @Select("SELECT COUNT(*) > 0 FROM room_participant WHERE room_number = #{roomNumber} AND participant_id = #{participantId}")
  boolean existsParticipant(@Param("roomNumber") String roomNumber, @Param("participantId") String participantId);

  @Select("SELECT room_number FROM room_participant WHERE participant_id = #{participantId}")
  String findRoomNumberByParticipant(@Param("participantId") String participantId);

  @Insert("MERGE INTO room_gate (room_number) KEY (room_number) VALUES (#{roomNumber})")
  int ensureRoomGate(@Param("roomNumber") String roomNumber);

  @Select("SELECT room_number FROM room_gate WHERE room_number = #{roomNumber} FOR UPDATE")
  String lockRoomGate(@Param("roomNumber") String roomNumber);

  @Select("SELECT room_number, game_id, creator_id FROM room_game WHERE room_number = #{roomNumber}")
  RoomGame findRoomGame(@Param("roomNumber") String roomNumber);

  @Select("SELECT room_number, participant_id, display_name, slot_number, cpu FROM room_participant "
      + "WHERE room_number = #{roomNumber} ORDER BY slot_number")
  java.util.List<RoomParticipant> findParticipants(@Param("roomNumber") String roomNumber);

  @Insert("INSERT INTO room_game (room_number, game_id, creator_id) "
      + "VALUES (#{roomNumber}, #{gameId}, #{creatorId})")
  int createRoomGame(@Param("roomNumber") String roomNumber, @Param("gameId") String gameId,
      @Param("creatorId") String creatorId);

  @Insert("INSERT INTO room_participant (room_number, participant_id, display_name, slot_number, cpu) "
      + "VALUES (#{roomNumber}, #{participantId}, #{displayName}, #{slotNumber}, TRUE)")
  int insertCpuParticipant(@Param("roomNumber") String roomNumber, @Param("participantId") String participantId,
      @Param("displayName") String displayName, @Param("slotNumber") int slotNumber);

  @Insert("""
      INSERT INTO room_participant (room_number, participant_id, display_name, slot_number, cpu)
      SELECT #{roomNumber}, #{participantId}, #{displayName}, COALESCE(MAX(slot_number), 0) + 1, FALSE
      FROM room_participant
      WHERE room_number = #{roomNumber}
        AND NOT EXISTS (
          SELECT 1 FROM room_participant
          WHERE participant_id = #{participantId}
        )
        AND NOT EXISTS (
          SELECT 1 FROM room_game
                    WHERE room_number = #{roomNumber}
        )
      HAVING COUNT(*) < 4
      """)
  int joinIfVacant(@Param("roomNumber") String roomNumber, @Param("participantId") String participantId,
      @Param("displayName") String displayName);
}
