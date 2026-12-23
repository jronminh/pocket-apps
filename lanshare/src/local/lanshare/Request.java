package local.lanshare;

/** One line of the log: something offered to this phone or by it. */
final class Request {
    enum State { CONNECTING, WAITING, RUNNING, DONE, DECLINED, EXPIRED, BUSY, CANCELLED, LOST, FAILED }

    private static long last;

    /** Also the time it was made, in milliseconds. */
    final long id;
    final boolean incoming;
    volatile State state = State.CONNECTING;
    volatile String peer = "", name = "", error = "";
    /** One text and no files. */
    volatile boolean isText;
    volatile int count, finished;
    /** Bytes. Total is -1 when a size is unknown. */
    volatile long done, total;
    /** The received text, after it was accepted. */
    volatile String text;
    /** Where the only file was saved, or null. */
    volatile String place;
    /** Null for a line read from the disk. */
    volatile Transfer transfer;

    Request(boolean incoming) {
        this(next(0), incoming);
    }

    Request(long id, boolean incoming) {
        this.id = id;
        this.incoming = incoming;
        next(id);
    }

    /** Ids grow, also when two are made at once or the clock was set back. */
    private static synchronized long next(long seen) {
        if (seen > 0) return last = Math.max(last, seen);
        return last = Math.max(last + 1, System.currentTimeMillis());
    }

    boolean active() {
        return state.compareTo(State.RUNNING) <= 0;
    }

    /** This phone's user has to accept or decline it. */
    boolean asking() {
        return incoming && state == State.WAITING;
    }
}
