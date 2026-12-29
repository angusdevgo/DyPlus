package com.whl.quickjs.wrapper;

/* compiled from: r8-map-id-5e5b6c0122b1aa84dcccc5c2555d60abcb6d38ad2fa7472a3e43d706028409db */
/* loaded from: classes.dex */
public interface JSObjectCreator {
    JSArray newArray(QuickJSContext quickJSContext, long j);

    JSFunction newFunction(QuickJSContext quickJSContext, long j, long j2, int i);

    JSObject newObject(QuickJSContext quickJSContext, long j);
}
