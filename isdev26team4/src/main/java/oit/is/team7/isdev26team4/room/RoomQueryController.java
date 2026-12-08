package oit.is.team7.isdev26team4.room;

import java.security.Principal;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.server.ResponseStatusException;

@Controller
public class RoomQueryController {

  private static final int DEFAULT_ROOM_NUMBER = 1;
  private final ObjectProvider<RoomRepository> repositoryProvider;
  private final ObjectProvider<GameStartService> gameStartServiceProvider;

  public RoomQueryController(ObjectProvider<RoomRepository> repositoryProvider,
      ObjectProvider<GameStartService> gameStartServiceProvider) {
    this.repositoryProvider = repositoryProvider;
    this.gameStartServiceProvider = gameStartServiceProvider;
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
    return "redirect:/games/" + gameId;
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
