package cn.nanoturtle.rootmys9280.manager.rootmy;

import cn.nanoturtle.rootmys9280.manager.rootmy.IRootCallback;

interface IRootService {
    void setKsudAsset(String name);
    /** Device build ID (e.g. S9280ZCS6DZJ3), used to prefer the dedicated payload in samtimer/targets/<TAG>/. */
    void setTargetTag(String tag);
    /** Whether to disable KSU modules before late-load in this run (98260 path, executed in the root context). */
    void setDisableModules(boolean disable);
    /** Disable KernelSU's su compatibility mode after completion (hide /system/bin/su). */
    void setHideSuCompat(boolean hide);
    /** Use patched ksud soft-reboot: rerun module staging + restart zygote (not a full reboot on KDP). */
    void softReboot();
    void runExploit(IRootCallback callback);
    boolean isReady();
    boolean isRooted();
    void destroy();
}
