package cn.mcai.client;

import cn.mcai.network.ControlEffectPayload;

import java.util.concurrent.TimeUnit;

public final class ClientControlState {
    private static volatile State state = State.INACTIVE;

    private ClientControlState() {
    }

    public static void apply(ControlEffectPayload payload) {
        if (!payload.reverse() || payload.durationSeconds() <= 0) {
            clear();
            return;
        }

        long expiresAt = System.nanoTime() + TimeUnit.SECONDS.toNanos(payload.durationSeconds());
        state = new State(true, expiresAt);
    }

    public static boolean isReversed() {
        State current = state;
        if (!current.active()) {
            return false;
        }
        if (System.nanoTime() - current.expiresAtNanos() < 0L) {
            return true;
        }

        state = State.INACTIVE;
        return false;
    }

    public static void clear() {
        state = State.INACTIVE;
    }

    private record State(boolean active, long expiresAtNanos) {
        private static final State INACTIVE = new State(false, 0L);
    }
}
