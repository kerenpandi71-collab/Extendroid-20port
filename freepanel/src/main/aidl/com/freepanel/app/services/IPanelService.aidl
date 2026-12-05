package com.freepanel.app.services;

interface IPanelService {
    String executeCommand(String cmd);
    boolean isRunningAsShell();
    String launchAppOnDisplay(String packageName, int displayId);
    String grantPermissions(in List<String> perms);
    String exitTasks(String packageName);
    String dispatchKey(int keyCode, int action, int displayID, int metaState);
    String dispatch(in MotionEvent event, int displayID);
    String setBuiltInDisplayPowerMode(int mode);
    boolean goToSleep();
    boolean isDisplayActive();
    boolean wakeUp();
}
