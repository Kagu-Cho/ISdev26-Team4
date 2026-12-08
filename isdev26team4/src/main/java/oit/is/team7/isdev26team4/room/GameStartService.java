package oit.is.team7.isdev26team4.room;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import oit.is.team7.isdev26team4.game.GameRepository;
import oit.is.team7.isdev26team4.game.GameRepository.GameState;
import oit.is.team7.isdev26team4.game.GameRepository.PlayerState;
import oit.is.team7.isdev26team4.game.MovementService.GameStatus;
import oit.is.team7.isdev26team4.result.GraduationService.EnrollmentStatus;

@Service
public class GameStartService {

  private static final int PLAYER_CAPACITY = 4;
  private final RoomRepository repository;
  private final GameRepository gameRepository;

  public GameStartService(RoomRepository repository, GameRepository gameRepository) {
    this.repository = repository;
    this.gameRepository = gameRepository;
  }

  public record StartView(boolean canStart, boolean started, int version, String gameId) {
  }

  public StartView startView(int roomNumber, String participantId) {
    String room = String.valueOf(roomNumber);
    List<RoomRepository.RoomParticipant> participants = repository.findParticipants(room);
    RoomRepository.RoomGame roomGame = repository.findRoomGame(room);
    GameState game = roomGame == null ? null
        : gameRepository.findById(UUID.fromString(roomGame.gameId()))
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "saved room game state is unavailable"));
    String creatorId = game == null
        ? participants.isEmpty() ? null : participants.getFirst().participantId()
        : roomGame.creatorId();
    boolean started = game != null && game.status() != GameStatus.WAITING;
    boolean canStart = participantId != null && participantId.equals(creatorId)
        && !started && !participants.isEmpty();
    return new StartView(canStart, started, game == null ? 0 : Math.toIntExact(game.version()),
        roomGame == null ? null : roomGame.gameId());
  }

  @Transactional
  public String start(int roomNumber, String participantId, int expectedVersion) {
    String room = String.valueOf(roomNumber);
    repository.ensureRoomGate(room);
    repository.lockRoomGate(room);

    List<RoomRepository.RoomParticipant> participants = repository.findParticipants(room);
    if (participants.isEmpty()) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "at least one participant is required to start");
    }

    RoomRepository.RoomGame existingGame = repository.findRoomGame(room);
    String creatorId = existingGame == null
        ? participants.getFirst().participantId()
        : existingGame.creatorId();
    if (!creatorId.equals(participantId)) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "only the room creator can start the game");
    }
    if (existingGame != null) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "game has already started");
    }
    if (expectedVersion != 0) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "game version is stale");
    }
    if (participants.size() > PLAYER_CAPACITY) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "room has too many participants");
    }

    UUID gameId = UUID.randomUUID();
    List<PlayerState> players = new ArrayList<>(PLAYER_CAPACITY);
    List<UUID> turnOrder = new ArrayList<>(PLAYER_CAPACITY);
    for (int slot = 1; slot <= PLAYER_CAPACITY; slot++) {
      RoomRepository.RoomParticipant participant;
      if (slot <= participants.size()) {
        participant = participants.get(slot - 1);
      } else {
        int cpuNumber = slot - participants.size();
        String cpuId = UUID.randomUUID().toString();
        participant = new RoomRepository.RoomParticipant(room, cpuId, "CPU " + cpuNumber, slot, true);
        int inserted = repository.insertCpuParticipant(room, cpuId, participant.displayName(), slot);
        if (inserted != 1) {
          throw new ResponseStatusException(HttpStatus.CONFLICT, "could not fill an empty player slot");
        }
      }

      UUID gameParticipantId = UUID.randomUUID();
      boolean cpu = participant.cpu();
      players.add(new PlayerState(gameParticipantId, slot, cpu ? null : participant.participantId(),
          participant.displayName(), 1, 0, 50, 0, 10000, cpu, false,
          EnrollmentStatus.ENROLLED, 0, false, 0, 0, false, 0));
      turnOrder.add(gameParticipantId);
    }

    GameState waiting = new GameState(gameId, GameStatus.WAITING, 1, 0, turnOrder, players, 0);
    gameRepository.insert(waiting);
    GameState playing = new GameState(gameId, GameStatus.PLAYING, 1, 1, turnOrder, players, 1);
    if (!gameRepository.update(playing, 0)) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "game state changed while starting");
    }
    repository.createRoomGame(room, gameId.toString(), creatorId);
    return gameId.toString();
  }
}
