package oit.is.team7.isdev26team4.room;

import java.security.Principal;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import oit.is.team7.isdev26team4.event.SseEventHub;

@Controller
public class RoomQueryController {

  private static final int DEFAULT_ROOM_NUMBER = 1;
  private final ObjectProvider<RoomRepository> repositoryProvider;
  private final ObjectProvider<GameStartService> gameStartServiceProvider;
  private final ObjectProvider<SseEventHub> sseEventHubProvider;

  public RoomQueryController(ObjectProvider<RoomRepository> repositoryProvider,
      ObjectProvider<GameStartService> gameStartServiceProvider,
      ObjectProvider<SseEventHub> sseEventHubProvider) {
    this.repositoryProvider = repositoryProvider;
    this.gameStartServiceProvider = gameStartServiceProvider;
    this.sseEventHubProvider = sseEventHubProvider;
  }

  @GetMapping({ "/Enter", "/Enter/{roomNumber}" })
  public String showRoom(@PathVariable(name = "roomNumber", required = false) String roomNumber, Principal principal,
      Model model) {
    int number = parseRoomNumber(roomNumber);
    RoomView room = roomView(number);
    RoomRepository repository = repositoryProvider.getIfAvailable();
    String joinedRoomNumber = principal == null || repository == null
        ? null
        : repository.findRoomNumberByParticipant(principal.getName());
    model.addAttribute("room", room);
    model.addAttribute("roomNumber", number);
    model.addAttribute("isLoggedIn", principal != null && principal.getName() != null);
    model.addAttribute("canJoinRoom", joinedRoomNumber == null);
    model.addAttribute("alreadyJoinedRoom", String.valueOf(number).equals(joinedRoomNumber));
    model.addAttribute("joinedOtherRoom", joinedRoomNumber != null && !String.valueOf(number).equals(joinedRoomNumber));
    model.addAttribute("joinedRoomNumber", joinedRoomNumber);
    GameStartService startService = gameStartServiceProvider.getIfAvailable();
    GameStartService.StartView startView = startService == null
        ? new GameStartService.StartView(false, false, 0, null)
        : startService.startView(number, principal == null ? null : principal.getName());
    model.addAttribute("canStartGame", startView.canStart());
    model.addAttribute("gameStarted", startView.started());
    model.addAttribute("gameId", startView.gameId());
    model.addAttribute("canViewGame", startView.started() && startView.gameId() != null
        && String.valueOf(number).equals(joinedRoomNumber));
    model.addAttribute("startVersion", startView.version());
    return "room";
  }

  @GetMapping("/Enter/{roomNumber}/events")
  public SseEmitter roomEvents(
      @PathVariable String roomNumber,
      @RequestParam(name = "knownParticipants", defaultValue = "0") int knownParticipants,
      @RequestParam(name = "knownStarted", defaultValue = "false") boolean knownStarted,
      Principal principal) {
    if (principal == null || principal.getName() == null || principal.getName().isBlank()) {
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "login is required");
    }
    if (knownParticipants < 0) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "knownParticipants must not be negative");
    }

    int number = parseRoomNumber(roomNumber);
    RoomRepository repository = repositoryProvider.getIfAvailable();
    GameStartService startService = gameStartServiceProvider.getIfAvailable();
    SseEventHub hub = sseEventHubProvider.getIfAvailable();
    if (repository == null || startService == null || hub == null) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "room event service is unavailable");
    }

    String key = roomEventKey(number);
    SseEmitter emitter = hub.subscribe(key);
    int currentParticipants = repository.countParticipants(String.valueOf(number));
    boolean currentStarted = startService.startView(number, principal.getName()).started();
    if (currentParticipants > knownParticipants || currentStarted != knownStarted) {
      hub.publishUpdate(key);
    }
    return emitter;
  }

  @Transactional
  @PostMapping({ "/Enter/{roomNumber}/participants", "/Enter/participants" })
  public String joinRoom(
      @PathVariable(name = "roomNumber", required = false) String roomNumber,
      Principal principal) {
    if (principal == null) {
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "login is required");
    }

    int number = parseRoomNumber(roomNumber);
    RoomRepository repository = repositoryProvider.getIfAvailable();
    if (repository == null) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "room repository is unavailable");
    }

    String participantId = principal.getName();
    String targetRoomNumber = String.valueOf(number);
    repository.ensureRoomGate(targetRoomNumber);
    repository.lockRoomGate(targetRoomNumber);
    String joinedRoomNumber = repository.findRoomNumberByParticipant(participantId);
    if (joinedRoomNumber != null) {
      if (joinedRoomNumber.equals(targetRoomNumber)) {
        return "redirect:/Enter/" + number;
      }
      throw new ResponseStatusException(HttpStatus.CONFLICT, "participant has already joined another room");
    }

    try {
      if (repository.joinIfVacant(targetRoomNumber, participantId, participantId) == 0) {
        joinedRoomNumber = repository.findRoomNumberByParticipant(participantId);
        if (targetRoomNumber.equals(joinedRoomNumber)) {
          return "redirect:/Enter/" + number;
        }
        if (joinedRoomNumber != null) {
          throw new ResponseStatusException(HttpStatus.CONFLICT, "participant has already joined another room");
        }
        throw new ResponseStatusException(HttpStatus.CONFLICT, "room is full");
      }
      publishRoomUpdateAfterCommit(number);
    } catch (DuplicateKeyException exception) {
      joinedRoomNumber = repository.findRoomNumberByParticipant(participantId);
      if (targetRoomNumber.equals(joinedRoomNumber)) {
        return "redirect:/Enter/" + number;
      }
      if (joinedRoomNumber != null) {
        throw new ResponseStatusException(HttpStatus.CONFLICT, "participant has already joined another room",
            exception);
      }
      throw new ResponseStatusException(HttpStatus.CONFLICT, "room is full", exception);
    }

    return "redirect:/Enter/" + number;
  }

  @PostMapping("/Enter/{roomNumber}/start")
  public String startGame(@PathVariable String roomNumber, Principal principal,
      @org.springframework.web.bind.annotation.RequestParam(defaultValue = "0") int version) {
    if (principal == null) {
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "login is required");
    }
    int number = parseRoomNumber(roomNumber);
    GameStartService startService = gameStartServiceProvider.getIfAvailable();
    if (startService == null) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "game start service is unavailable");
    }
    String gameId = startService.start(number, principal.getName(), version);
    publishRoomUpdate(number);
    return "redirect:/games/" + gameId;
  }

  private void publishRoomUpdateAfterCommit(int roomNumber) {
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
        @Override
        public void afterCommit() {
          publishRoomUpdate(roomNumber);
        }
      });
    } else {
      publishRoomUpdate(roomNumber);
    }
  }

  private void publishRoomUpdate(int roomNumber) {
    SseEventHub hub = sseEventHubProvider.getIfAvailable();
    if (hub != null) {
      hub.publishUpdate(roomEventKey(roomNumber));
    }
  }

  private static String roomEventKey(int roomNumber) {
    return "room:" + roomNumber;
  }

  private RoomView roomView(int roomNumber) {
    RoomRepository repository = repositoryProvider.getIfAvailable();
    if (repository == null) {
      return RoomView.of(roomNumber);
    }
    int participantCount = repository.countParticipants(String.valueOf(roomNumber));
    return new RoomView("Room(" + roomNumber + ")", participantCount, 4 - participantCount);
  }

  private int parseRoomNumber(String roomNumber) {
    if (roomNumber == null) {
      return DEFAULT_ROOM_NUMBER;
    }

    try {
      return Integer.parseInt(roomNumber);
    } catch (NumberFormatException exception) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "room number must be a number", exception);
    }
  }
}
