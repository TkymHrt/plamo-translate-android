package dev.rodin.mt;

import java.util.concurrent.atomic.AtomicBoolean;

final class Native {
    static { System.loadLibrary("rodinmt"); }
    private Native() {}
    interface Prefix { void accept(byte[] bytes); }
    static native long open(byte[] path);
    static native void close(long handle);
    static native byte[] translate(long handle, boolean toJapanese, byte[] source,
                                   AtomicBoolean cancelled, boolean[] truncated, Prefix progress);
}
