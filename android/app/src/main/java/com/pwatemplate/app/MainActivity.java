package com.pwatemplate.app;

import android.os.Bundle;
import com.getcapacitor.BridgeActivity;
import com.capacitorjs.plugins.localnotifications.LocalNotificationsPlugin;

public class MainActivity extends BridgeActivity {
    @Override
    public void onCreate(Bundle savedInstanceState) {
        registerPlugin(DownloaderPlugin.class);
        registerPlugin(LocalNotificationsPlugin.class);
        registerPlugin(BackgroundPollerPlugin.class);
        super.onCreate(savedInstanceState);
    }
}
