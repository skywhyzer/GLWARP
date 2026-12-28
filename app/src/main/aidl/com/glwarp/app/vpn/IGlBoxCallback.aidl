package com.glwarp.app.vpn;

oneway interface IGlBoxCallback {
    void onLog(int level, String message);
    void onRevoked();
}
