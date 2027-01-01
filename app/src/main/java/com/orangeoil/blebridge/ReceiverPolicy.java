package com.orangeoil.blebridge;

/** Pure decision logic; callback success, not merely service presence, establishes READY. */
final class ReceiverPolicy {
    enum Decision { WAIT_BLUETOOTH, WAIT_START, HEALTHY, WAIT_CONNECTED, START }
    static Decision decide(boolean radioOn,boolean starting,boolean ready,boolean resources,boolean clientConnected) {
        if (!radioOn) return Decision.WAIT_BLUETOOTH;
        if (starting) return Decision.WAIT_START;
        if (ready && resources) return Decision.HEALTHY;
        if (clientConnected && resources) return Decision.WAIT_CONNECTED;
        return Decision.START;
    }
}
