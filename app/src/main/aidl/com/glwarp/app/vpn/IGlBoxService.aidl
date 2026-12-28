package com.glwarp.app.vpn;

import com.glwarp.app.vpn.IGlBoxCallback;

interface IGlBoxService {
    String startVpn(
        String configJson,
        int mtu,
        String appSplitModeId,
        in String[] validPackages,
        in String[] excludedRoutes,
        IGlBoxCallback callback
    );
    void stopVpn();
    long[] getStats();
    int urlTest(String configJson, String outboundTag, String testUrl, int timeoutMs);
}
