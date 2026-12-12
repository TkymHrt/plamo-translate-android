package dev.rodin.mt;

import java.util.concurrent.atomic.AtomicBoolean;

final class Native {
    static { System.loadLibrary("rodinmt"); }
    private Native() {}
    interface Progress {
        void accept(byte[] prefix, int prompt, int generated, long evalNanos, long genNanos, int stop);
    }
    static native long open(byte[] path);
    static native void close(long handle);
    static native int count(long handle, byte[] source);
    static native byte[] translate(long handle, byte[] from, byte[] to, byte[] form, byte[] source,
                                   AtomicBoolean cancelled, boolean stream, boolean debug, Progress progress);
}
