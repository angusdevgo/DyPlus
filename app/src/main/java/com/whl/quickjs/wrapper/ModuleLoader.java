package com.whl.quickjs.wrapper;

/* compiled from: r8-map-id-5e5b6c0122b1aa84dcccc5c2555d60abcb6d38ad2fa7472a3e43d706028409db */
/* loaded from: classes.dex */
public abstract class ModuleLoader {
    public abstract byte[] getModuleBytecode(String str);

    public abstract String getModuleStringCode(String str);

    public abstract boolean isBytecodeMode();

    public String moduleNormalizeName(String str, String str2) {
        return str2;
    }
}
