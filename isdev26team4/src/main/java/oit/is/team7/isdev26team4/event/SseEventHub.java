package oit.is.team7.isdev26team4.event;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** SSE 接続をキーごとに管理し、状態更新イベントを一度だけ配信する。 */
@Component
public class SseEventHub {

  private static final long EMITTER_TIMEOUT_MILLIS = 30L * 60L * 1000L;
  private final ConcurrentHashMap<String, Set<SseEmitter>> emitters = new ConcurrentHashMap<>();

  public SseEmitter subscribe(String key) {
    SseEmitter emitter = new SseEmitter(EMITTER_TIMEOUT_MILLIS);
    emitters.compute(key, (ignored, subscribers) -> {
      Set<SseEmitter> current = subscribers == null ? ConcurrentHashMap.newKeySet() : subscribers;
      current.add(emitter);
      return current;
    });
    Runnable cleanup = () -> remove(key, emitter);
    emitter.onCompletion(cleanup);
    emitter.onTimeout(cleanup);
    emitter.onError(ignored -> cleanup.run());
    return emitter;
  }

  public void publishUpdate(String key) {
    AtomicReference<List<SseEmitter>> subscribers = new AtomicReference<>(List.of());
    emitters.computeIfPresent(key, (ignored, current) -> {
      subscribers.set(new ArrayList<>(current));
      return null;
    });
    if (subscribers.get().isEmpty()) {
      return;
    }
    for (SseEmitter emitter : subscribers.get()) {
      try {
        emitter.send(SseEmitter.event().name("update").data("update"));
      } catch (IOException | IllegalStateException exception) {
        // 切断済みクライアントには配信できないため、残りの購読者への配信を継続する。
      } finally {
        emitter.complete();
      }
    }
  }

  private void remove(String key, SseEmitter emitter) {
    emitters.computeIfPresent(key, (ignored, subscribers) -> {
      subscribers.remove(emitter);
      return subscribers.isEmpty() ? null : subscribers;
    });
  }
}
