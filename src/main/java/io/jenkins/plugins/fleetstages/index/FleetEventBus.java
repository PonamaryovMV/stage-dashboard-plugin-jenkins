package io.jenkins.plugins.fleetstages.index;

import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Thread-safe bounded SSE pub/sub event bus and monotonic revision counter
 * notifying UI clients of pipeline/stage updates (FR-27).
 */
public final class FleetEventBus {

    public static final int MAX_SUBSCRIBERS = 100;
    private static final int QUEUE_CAPACITY = 64;
    private static final String CLOSE_SENTINEL = "\u0000CLOSE";
    private static final FleetEventBus INSTANCE = new FleetEventBus();

    private final ConcurrentLinkedDeque<Subscription> subscribers = new ConcurrentLinkedDeque<>();
    private final AtomicLong revision = new AtomicLong(1L);

    private FleetEventBus() {
    }

    public static FleetEventBus get() {
        return INSTANCE;
    }

    public long currentRevision() {
        return revision.get();
    }

    /**
     * Registers a new SSE subscriber, evicting and closing the oldest subscriber if capacity is reached.
     */
    public Subscription subscribe() {
        while (subscribers.size() >= MAX_SUBSCRIBERS) {
            Subscription evicted = subscribers.pollFirst();
            if (evicted == null) {
                break;
            }
            evicted.signalClosed();
        }
        Subscription sub = new Subscription(this);
        subscribers.addLast(sub);
        return sub;
    }

    public void unsubscribe(Subscription sub) {
        if (sub != null) {
            subscribers.remove(sub);
        }
    }

    public void publish(String scopePrefix) {
        revision.incrementAndGet();
        String payload = scopePrefix != null ? scopePrefix : "";
        for (Subscription sub : subscribers) {
            if (!sub.queue.offer(payload)) {
                sub.queue.poll();
                if (!sub.queue.offer(payload)) {
                    // Queue remains saturated under concurrent burst; latest revision counter is still updated.
                }
            }
        }
    }

    public int subscriberCount() {
        return subscribers.size();
    }

    /**
     * Subscription handle backed by a bounded {@link BlockingQueue}.
     */
    public static final class Subscription implements AutoCloseable {
        private final FleetEventBus bus;
        private final BlockingQueue<String> queue = new LinkedBlockingQueue<>(QUEUE_CAPACITY);
        private volatile boolean closed;

        private Subscription(FleetEventBus bus) {
            this.bus = bus;
        }

        public String poll(long timeout, TimeUnit unit) throws InterruptedException {
            if (closed) {
                return null;
            }
            String ev = queue.poll(timeout, unit);
            return CLOSE_SENTINEL.equals(ev) ? null : ev;
        }

        public boolean isClosed() {
            return closed;
        }

        private void signalClosed() {
            closed = true;
            queue.clear();
            if (!queue.offer(CLOSE_SENTINEL)) {
                queue.poll();
                if (!queue.offer(CLOSE_SENTINEL)) {
                    // Already closed flag handles poll() exit.
                }
            }
        }

        @Override
        public void close() {
            closed = true;
            bus.unsubscribe(this);
        }
    }
}
