package com.pumpup.jrpc.helidon;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

import io.helidon.common.media.type.MediaTypes;
import io.helidon.http.sse.SseEvent;
import io.helidon.webserver.sse.SseSink;

import com.pumpup.jrpc.api.EventEmitter;

/// `EventEmitter<E>` backed by a Helidon `SseSink`. Each `send` writes one SSE
/// event with a monotonic `id` and `application/json` media type so Helidon's
/// JSON Binding writer serialises the payload.
///
/// Owns a single virtual thread that ticks at `keepAliveInterval` for keep-alive
/// emission. **The actual emit is currently a no-op** — Helidon 4.4.1's
/// `DataWriterSseSink.emit` corrupts the next event when given a comment-only
/// `SseEvent`. Putting the `sink.emit(...)` call back is a one-liner once
/// upstream is fixed. `AutoCloseable.close()` interrupts the thread.
///
/// `SseSink.emit` blocks for backpressure and throws once the response is
/// committed-and-closed (client disconnect) — both desired behaviours for the
/// `EventEmitter` contract. Data emits and keep-alive emits are serialised on
/// `this` so they can't interleave at the byte level. `closed` is `volatile`
/// because the keep-alive vthread reads it outside the synchronized block (we
/// don't want to hold the lock during `Thread.sleep`).
final class SseEventEmitter<E> implements EventEmitter<E>, AutoCloseable {
  private final SseSink sink;
  private final AtomicLong seq = new AtomicLong(0);
  private final Thread keepAliveThread;
  private volatile boolean closed = false;

  /// Wrap an `SseSink` opened by the dispatcher and start the keep-alive vthread.
  SseEventEmitter(SseSink sink, Duration keepAliveInterval) {
    this.sink = sink;
    this.keepAliveThread = Thread.ofVirtual()
        .name("rpc-sse-keepalive")
        .start(() -> runKeepAlive(keepAliveInterval));
  }

  /// Emit one event. The id auto-increments so SSE clients can resume via
  /// `Last-Event-ID` on reconnect.
  @Override
  public synchronized void send(E event) {
    var sse = SseEvent.builder()
        .id(String.valueOf(seq.incrementAndGet()))
        .mediaType(MediaTypes.APPLICATION_JSON)
        .data(event)
        .build();
    sink.emit(sse);
  }

  /// Periodic keep-alive loop — runs on a virtual thread. Sleep for `interval`,
  /// emit a comment, repeat. Exits cleanly on interrupt (from `close`) or any
  /// emit failure (sink closed mid-write).
  private void runKeepAlive(Duration interval) {
    try {
      while (!closed) {
        Thread.sleep(interval);
        emitKeepAlive();
      }
    } catch (InterruptedException ignored) {
      // close() interrupted us — exit
    } catch (Exception ignored) {
      // Sink closed mid-emit — exit; dispatcher's outer try-with-resources logs the original cause.
    }
  }

  /// Send one SSE comment. Synchronized so it can't interleave with a `send(...)`
  /// in flight on the request thread. Re-checks `closed` inside the lock to
  /// avoid an emit racing with `close()`.
  ///
  /// Currently a no-op — see the class doc.
  private synchronized void emitKeepAlive() {
    if (closed) {
    }
    // sink.emit(SseEvent.builder().comment("keep-alive").build());  // re-enable when upstream Helidon fix lands
  }

  /// Stop the keep-alive vthread. Called by the dispatcher's try-with-resources
  /// before the underlying sink itself is closed.
  @Override
  public void close() {
    closed = true;
    keepAliveThread.interrupt();
  }
}
