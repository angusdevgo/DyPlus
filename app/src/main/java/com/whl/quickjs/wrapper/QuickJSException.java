package com.whl.quickjs.wrapper;

/* compiled from: r8-map-id-5e5b6c0122b1aa84dcccc5c2555d60abcb6d38ad2fa7472a3e43d706028409db */
/* loaded from: classes2.dex */
public class QuickJSException extends RuntimeException {
    private final boolean jsError;

    public QuickJSException(String str, boolean z) {
        super(str);
        this.jsError = z;
    }

    public boolean isJSError() {
        return this.jsError;
    }

    public QuickJSException(String str) {
        this(str, false);
    }
}
