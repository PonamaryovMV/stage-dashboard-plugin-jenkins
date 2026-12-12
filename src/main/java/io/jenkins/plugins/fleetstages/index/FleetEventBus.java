package io.jenkins.plugins.fleetstages.index;

import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Thread-safe bounded SSE pub/sub event bus notifying UI clients of pipeline/stage updates (FR-27).
 */
public final class FleetEventBus {

    public static final int MAX_SUBSCRIBERS = 100;
    private static final int QUEUE_CAPACITY = 64;
    private static final FleetEventBus INSTANCE = new FleetEventBus();

    private final ConcurrentLinkedDeque<Subscription> subscribers = new ConcurrentLinkedDeque<>();

    private FleetEventBus() {
    }

    public static FleetEventBus get() {
        return INSTANCE;
    }

    /**
     * Registers a new SSE subscriber, evicting the oldest subscriber if capacity is reached.
     */
    public Subscription subscribe() {
        while (subscribers.size() >= MAX_SUBSCRIBERS) {
            Subscription evicted = subscribers.pollFirst();
            if (evicted == null) {
                break;
            }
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
        String payload = scopePrefix != null ? scopePrefix : "";
        for (Subscription sub : subscribers) {
            sub.queue.offer(payload);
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

        private Subscription(FleetEventBus bus) {
            this.bus = bus;
        }

        public String poll(long timeout, TimeUnit unit) throws InterruptedException {
            return queue.poll(timeout, unit);
        }

        @Override
        public void close() {
            bus.unsubscribe(this);
        }
    }
}
