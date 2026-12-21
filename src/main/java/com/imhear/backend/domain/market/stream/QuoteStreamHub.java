package com.imhear.backend.domain.market.stream;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/** No database or socket I/O under these locks. Capacity includes writers still stuck in socket I/O. */
public final class QuoteStreamHub {
    private final int maxConnections;
    private final int bufferSize;
    private final Set<Session> subscribers = new HashSet<>();
    private int admitted;

    public QuoteStreamHub(int maxConnections, int bufferSize) {
        if (maxConnections < 1 || bufferSize < 1) throw new IllegalArgumentException("Invalid stream limits");
        this.maxConnections = maxConnections;
        this.bufferSize = bufferSize;
    }

    public synchronized Session subscribe(String symbol) {
        if (symbol == null || !symbol.matches("[0-9]{6}")) throw new StreamFailure("INVALID_MARKET_QUERY");
        if (admitted >= maxConnections) throw new StreamFailure("STREAM_CAPACITY");
        var session = new Session(symbol);
        admitted++;
        subscribers.add(session);
        return session;
    }

    public void publish(StreamQuote quote) {
        for (var session : sessions()) if (session.symbol.equals(quote.symbol())) session.offer(quote);
    }

    public void failAll(String code) {
        for (var s : sessions()) s.fail(code);
    }

    private synchronized List<Session> sessions() {
        return List.copyOf(subscribers);
    }

    public synchronized int subscriberCount() {
        return subscribers.size();
    }

    public synchronized int admittedCount() {
        return admitted;
    }

    private synchronized void unsubscribe(Session session) {
        subscribers.remove(session);
    }

    private synchronized void release() {
        admitted--;
    }

    public record Frame(String name, StreamQuote data) {}

    public final class Session implements AutoCloseable {
        private final String symbol;
        private final ArrayDeque<Frame> queue = new ArrayDeque<>();
        private StreamQuote latest;
        private boolean initialized;
        private boolean closed;
        private boolean writing;
        private boolean released;
        private String failure;
        private long writeStarted;

        private Session(String symbol) {
            this.symbol = symbol;
        }

        public synchronized void initialize(StreamQuote snapshot) {
            if (closed) throw new StreamFailure(failure == null ? "STREAM_CLOSED" : failure);
            if (initialized || !symbol.equals(snapshot.symbol()) || snapshot.orderKey() == null) {
                throw new StreamFailure("STREAM_SNAPSHOT_UNORDERED");
            }
            var buffered = List.copyOf(queue);
            queue.clear();
            latest = snapshot;
            initialized = true;
            queue.add(new Frame("snapshot", snapshot));
            for (var f : buffered) offer(f.data());
            notifyAll();
            if (closed) throw new StreamFailure(failure);
        }

        private synchronized void offer(StreamQuote quote) {
            if (closed) return;
            if (initialized) {
                if (!latest.dataset().equals(quote.dataset())) {
                    fail("STREAM_ORDER_CONFLICT");
                    return;
                }
                int order = quote.orderKey().compareTo(latest.orderKey());
                if (order < 0) return;
                if (order == 0) {
                    if (!latest.sameValue(quote)) fail("STREAM_ORDER_CONFLICT");
                    return;
                }
            }
            if (queue.size() >= bufferSize) {
                fail("STREAM_OVERFLOW");
                return;
            }
            queue.add(new Frame("quote.updated", quote));
            if (initialized) latest = quote;
            notifyAll();
        }

        public synchronized Frame next(long timeout, TimeUnit unit) throws InterruptedException {
            long remaining = unit.toNanos(timeout);
            long deadline = System.nanoTime() + remaining;
            while (queue.isEmpty() && !closed && remaining > 0) {
                TimeUnit.NANOSECONDS.timedWait(this, remaining);
                remaining = deadline - System.nanoTime();
            }
            return queue.poll();
        }

        public synchronized String failure() {
            return failure;
        }

        public synchronized boolean closed() {
            return closed;
        }

        public synchronized int queued() {
            return queue.size();
        }

        public synchronized boolean startWriting() {
            if (closed) return false;
            writing = true;
            return true;
        }

        public synchronized void beginWrite() {
            writeStarted = System.nanoTime();
        }

        public synchronized void endWrite() {
            writeStarted = 0;
        }

        public synchronized void expireWrite(long maxNanos) {
            if (writeStarted != 0 && System.nanoTime() - writeStarted > maxNanos) fail("STREAM_SLOW_CLIENT");
        }

        public synchronized void finishWriting() {
            writing = false;
            close();
        }

        public synchronized void fail(String code) {
            if (closed) return;
            failure = code;
            close();
        }

        @Override
        public synchronized void close() {
            closed = true;
            queue.clear();
            unsubscribe(this);
            if (!writing && !released) {
                released = true;
                release();
            }
            notifyAll();
        }
    }

    public void expireWrites(long maxNanos) {
        for (var session : sessions()) session.expireWrite(maxNanos);
    }
}
