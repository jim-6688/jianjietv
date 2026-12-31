package com.gathin.tvhome;

import android.accessibilityservice.AccessibilityService;
import android.view.accessibility.AccessibilityEvent;

/**
 * 仅用于把桌面选中的配置地址填进 TVBox 的设置页（{@link TvBoxConfigSync}）。
 *
 * <p>不请求按键过滤、不监听任何事件，只是让系统允许读取窗口节点；启用它不会改变遥控器行为。
 * 单独做成服务而不是挂在 HomeKeyService 上，是因为 HomeKeyService 的 directBootAware
 * 在部分国产固件上绑定不上，而普通声明的无障碍服务可以正常绑定。
 */
public class TvBoxSyncService extends AccessibilityService {

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        TvBoxConfigSync.setService(this);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // 不监听事件，TvBoxConfigSync 按需轮询窗口节点。
    }

    @Override
    public void onInterrupt() {
    }

    @Override
    public void onDestroy() {
        TvBoxConfigSync.setService(null);
        super.onDestroy();
    }
}
