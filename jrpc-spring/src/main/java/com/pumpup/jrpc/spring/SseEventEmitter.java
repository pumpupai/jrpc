package com.pumpup.jrpc.spring;

import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
import lombok.extern.java.Log;

import org.springframework.web.servlet.function.ServerResponse.SseBuilder;

import com.pumpup.jrpc.api.EventEmitter;

/// `EventEmitter<E>` backed by Spring MVC's functional-router `SseBuilder`.
/// Each `send` writes one SSE event with a monotonic `id`; Jackson serialises
/// the payload as `application/json` automatically.
///
/// Owns a single virtual thread that ticks at `keepAliveInterval` and emits an
/// SSE comment. Unlike Helidon 4.4.1, Spring's SSE writer handles comment-only
/// events correctly, so keep-alive is enabled. `AutoCloseable.close()` interrupts
/// the thread. A failed keep-alive interrupts the procedure thread, so a
/// procedure parked between sends unwinds on client disconnect.
///
/// `SseBuilder.send(...)` throws `IOException` once the client disconnects —
/// both data sends and keep-alive sends bubble that up. Data emits and keep-
/// alive emits are serialised on `this` so they can't interleave at the byte
/// level. `closed` is `volatile` because the keep-alive vthread reads it
/// outside the synchronized block (we don't want to hold the lock during
/// `Thread.sleep`).
@Log
final class SseEventEmitter<E> implements EventEmitter<E>, AutoCloseable {
  private final SseBuilder sse;
  private final Thread procedure;
  private final AtomicLong seq = new AtomicLong(0);
  private final Thread keepAliveThread;
  private volatile boolean closed = false;

  /// Wrap the request's `SseBuilder`, flush the response headers, and start the keep-alive
  /// vthread. Runs on the procedure thread (inside `ServerResponse.sse`), which it captures.
  SseEventEmitter(SseBuilder sse, Duration keepAliveInterval) throws IOException {
    this.sse = sse;
    this.procedure = Thread.currentThread();
    // Tomcat holds the headers until the first byte — without this the client's open fires at the first tick.
    emitKeepAlive();
    this.keepAliveThread = Thread.ofVirtual()
        .name("rpc-sse-keepalive")
        .start(() -> runKeepAlive(keepAliveInterval));
  }

  /// Emit one event. The id auto-increments so SSE clients can resume via
  /// `Last-Event-ID` on reconnect.
  @Override
  public synchronized void send(E event) {
    try {
      sse.id(String.valueOf(seq.incrementAndGet())).send(event);
    } catch (IOException ex) {
      throw new RuntimeException(ex);
    }
  }

  /// Periodic keep-alive loop — runs on a virtual thread. Sleep, emit comment,
  /// repeat. Exits cleanly on interrupt (from `close`) or any emit failure
  /// (client disconnected mid-write), which also unparks the procedure.
  private void runKeepAlive(Duration interval) {
    try {
      while (!closed) {
        Thread.sleep(interval);
        emitKeepAlive();
      }
    } catch (InterruptedException ignored) {
      // close() interrupted us — exit
    } catch (Exception ignored) {
      // Client closed mid-emit — a procedure parked on a queue would never notice, so wake it.
      if (!closed)
        procedure.interrupt();
    }
  }

  /// Send one SSE comment. Synchronized so it can't interleave with a `send(...)`
  /// in flight on the request thread. Re-checks `closed` inside the lock to
  /// avoid an emit racing with `close()`.
  private synchronized void emitKeepAlive() throws IOException {
    if (closed)
      return;
    sse.comment("keep-alive").send();
  }

  /// Stop the keep-alive vthread. Called by the dispatcher when the procedure
  /// returns (try-with-resources).
  @Override
  public void close() {
    closed = true;
    keepAliveThread.interrupt();
  }
}
